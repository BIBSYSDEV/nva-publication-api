package no.unit.nva.publication.service.impl;

import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_PARTITION_KEY_NAME;
import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_SORT_KEY_NAME;
import static nva.commons.core.attempt.Try.attempt;

import java.util.HashMap;
import java.util.Map;
import no.unit.nva.publication.model.storage.CounterDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionConflictException;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

public class CristinIdentifierCounterService implements CounterService {

  public static final String UPDATING_COUNTER_EXCEPTION_MESSAGE =
      "Failed to update counter: it was busy on every attempt";
  private static final String COUNTER_BUSY_MESSAGE = "Counter is busy, attempt {} of {}: {}";
  private static final int INITIAL_VALUE = 10_000_000;
  private static final int MAX_ATTEMPTS = 5;
  private static final String COLUMN_NAME = "value";
  private static final String ONE = "1";
  private final DynamoDbClient client;
  private final Logger logger = LoggerFactory.getLogger(CristinIdentifierCounterService.class);
  private final String tableName;

  protected CristinIdentifierCounterService(DynamoDbClient client, String tableName) {
    this.client = client;
    this.tableName = tableName;
  }

  @Override
  public CounterDao fetch() {
    return attempt(() -> CounterDao.toGetItemRequest(tableName))
        .map(client::getItem)
        .map(CounterDao::fromGetItemResponse)
        .map(a -> a.orElse(new CounterDao(INITIAL_VALUE)))
        .orElseThrow();
  }

  private CounterDao incrementAndReturn() {
    Map<String, String> expressionAttributeNames = new HashMap<>();
    expressionAttributeNames.put("#ctr", COLUMN_NAME);

    Map<String, AttributeValue> expressionAttributeValues = new HashMap<>();
    expressionAttributeValues.put(":inc", AttributeValue.fromN(ONE));

    var updateItemRequest =
        UpdateItemRequest.builder()
            .tableName(tableName)
            .key(CounterDao.primaryKey())
            .updateExpression("ADD #ctr :inc")
            .expressionAttributeNames(expressionAttributeNames)
            .expressionAttributeValues(expressionAttributeValues)
            .conditionExpression(keyExistsCondition())
            .returnValues("UPDATED_NEW")
            .build();

    var updateItemResponse = client.updateItem(updateItemRequest);
    var updatedCount = updateItemResponse.attributes().get(COLUMN_NAME);
    return CounterDao.fromValue(Integer.parseInt(updatedCount.n()));
  }

  public CounterDao fetchCount(DynamoDbClient client) {
    var getItemRequest =
        GetItemRequest.builder()
            .tableName(tableName)
            .key(CounterDao.primaryKey())
            .projectionExpression("#ctr")
            .expressionAttributeNames(Map.of("#ctr", COLUMN_NAME))
            .build();

    var counter = client.getItem(getItemRequest);
    return CounterDao.fromGetItemResponse(counter).orElseThrow();
  }

  /**
   * Returns the next counter value. The counter is created on first use, and only when DynamoDB
   * reports that it is missing. Any other failure to increment leaves the counter untouched.
   */
  @Override
  public CounterDao next() {
    for (var attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      try {
        return incrementAndReturn();
      } catch (ConditionalCheckFailedException exception) {
        if (createCounterIfMissing()) {
          return CounterDao.fromValue(INITIAL_VALUE);
        }
      } catch (TransactionConflictException exception) {
        logger.warn(COUNTER_BUSY_MESSAGE, attempt, MAX_ATTEMPTS, exception.getMessage());
      }
    }
    throw new IllegalStateException(UPDATING_COUNTER_EXCEPTION_MESSAGE);
  }

  /**
   * Creates the counter unless another request has created it in the meantime.
   *
   * @return true if this call created the counter, false if it already existed.
   */
  private boolean createCounterIfMissing() {
    Map<String, AttributeValue> item = new HashMap<>(CounterDao.primaryKey());
    item.put(COLUMN_NAME, AttributeValue.fromN(String.valueOf(INITIAL_VALUE)));

    var putItemRequest =
        PutItemRequest.builder()
            .tableName(tableName)
            .item(item)
            .conditionExpression(keyNotExistsCondition())
            .build();
    try {
      client.putItem(putItemRequest);
      return true;
    } catch (ConditionalCheckFailedException exception) {
      return false;
    }
  }

  private static String keyNotExistsCondition() {
    return String.format(
        "attribute_not_exists(%s) AND attribute_not_exists(%s)",
        PRIMARY_KEY_PARTITION_KEY_NAME, PRIMARY_KEY_SORT_KEY_NAME);
  }

  private static String keyExistsCondition() {
    return String.format(
        "attribute_exists(%s) AND attribute_exists(%s)",
        PRIMARY_KEY_PARTITION_KEY_NAME, PRIMARY_KEY_SORT_KEY_NAME);
  }
}

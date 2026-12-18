package no.unit.nva.publication.service.impl;

import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_PARTITION_KEY_NAME;
import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_SORT_KEY_NAME;
import static nva.commons.core.attempt.Try.attempt;

import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.event.RetryOnRetryEvent;
import java.time.Duration;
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

  /**
   * The first wait when the counter is busy. Each later wait is about 1.5 times the one before,
   * give or take a random half, so the four waits between the five attempts take about 0.16 seconds
   * in all before the request fails.
   */
  static final Duration DEFAULT_RETRY_INTERVAL = Duration.ofMillis(20);

  private static final String RETRY_NAME = "incrementCristinIdentifierCounter";
  private static final String COUNTER_BUSY_MESSAGE = "Counter is busy, attempt {} of {}: {}";
  private static final int INITIAL_VALUE = 10_000_000;
  private static final int MAX_ATTEMPTS = 5;
  private static final Logger logger =
      LoggerFactory.getLogger(CristinIdentifierCounterService.class);
  private static final String COLUMN_NAME = "value";
  private static final String ONE = "1";
  private final DynamoDbClient client;
  private final String tableName;
  private final Retry retry;

  protected CristinIdentifierCounterService(DynamoDbClient client, String tableName) {
    this(client, tableName, DEFAULT_RETRY_INTERVAL);
  }

  CristinIdentifierCounterService(DynamoDbClient client, String tableName, Duration retryInterval) {
    this.client = client;
    this.tableName = tableName;
    this.retry = createRetry(retryInterval);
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
   * reports that it is missing. A busy counter is retried with a backoff. Any other failure to
   * increment leaves the counter untouched.
   */
  @Override
  public CounterDao next() {
    return retry.executeSupplier(this::incrementOrCreate);
  }

  private CounterDao incrementOrCreate() {
    try {
      return incrementAndReturn();
    } catch (ConditionalCheckFailedException exception) {
      return createCounterIfMissing() ? CounterDao.fromValue(INITIAL_VALUE) : incrementAndReturn();
    }
  }

  /** Retries only while another transaction holds the counter. */
  private static Retry createRetry(Duration retryInterval) {
    var retry =
        Retry.of(
            RETRY_NAME,
            RetryConfig.custom()
                .maxAttempts(MAX_ATTEMPTS)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(retryInterval))
                .retryExceptions(TransactionConflictException.class)
                .build());
    retry.getEventPublisher().onRetry(CristinIdentifierCounterService::logCounterBusy);
    return retry;
  }

  private static void logCounterBusy(RetryOnRetryEvent event) {
    logger.warn(
        COUNTER_BUSY_MESSAGE,
        event.getNumberOfRetryAttempts(),
        MAX_ATTEMPTS,
        event.getLastThrowable().getMessage());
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

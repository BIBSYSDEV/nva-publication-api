package no.unit.nva.publication.scopusmapping.adapter.dynamodb;

import static java.util.Collections.emptyList;
import static java.util.Objects.isNull;

import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Gatherers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.KeysAndAttributes;

/**
 * Reads items by their keys, with consistent reads and one {@code BatchGetItem} per 100 keys. Keys
 * that DynamoDB leaves unprocessed are asked for again after an exponential, randomized backoff, as
 * the {@code BatchGetItem} documentation recommends.
 */
final class BatchItemReader {

  static final int MAX_ATTEMPTS = 5;

  /**
   * The first wait before asking again. The waits grow by half each time, so a batch waits about
   * 0.8 seconds in all, and at most about 1.2 seconds, before it fails.
   */
  static final Duration DEFAULT_RETRY_INTERVAL = Duration.ofMillis(100);

  private static final int MAX_KEYS_PER_BATCH_GET = 100;
  private static final String RETRY_NAME = "batchGetItemUnprocessedKeys";
  private static final String ASKING_AGAIN_FOR_UNPROCESSED_KEYS =
      "DynamoDB left {} keys unprocessed in attempt {}, asking again after a backoff";
  private static final Logger logger = LoggerFactory.getLogger(BatchItemReader.class);

  private final DynamoDbClient client;
  private final String tableName;
  private final Retry retry;

  BatchItemReader(DynamoDbClient client, String tableName, Duration retryInterval) {
    this.client = client;
    this.tableName = tableName;
    this.retry = createRetry(retryInterval);
  }

  /**
   * Returns the items that exist. A key without an item gives nothing. A key given more than once
   * is read once, since {@code BatchGetItem} rejects duplicate keys.
   */
  List<Map<String, AttributeValue>> read(Collection<Map<String, AttributeValue>> keys) {
    return keys.stream()
        .distinct()
        .gather(Gatherers.windowFixed(MAX_KEYS_PER_BATCH_GET))
        .map(this::readBatch)
        .flatMap(List::stream)
        .toList();
  }

  /**
   * Reads one batch of keys in at most {@link #MAX_ATTEMPTS} requests. The cap counts requests, not
   * progress, so a batch that reads some of its keys in every request still fails when it is
   * reached. It fails instead of returning what it read, so an existing item is never reported as
   * missing.
   */
  private List<Map<String, AttributeValue>> readBatch(List<Map<String, AttributeValue>> keys) {
    var batchRead = new BatchRead(keys);
    var unreadKeyCount = retry.executeSupplier(batchRead::readUnreadKeys);
    if (unreadKeyCount > 0) {
      throw new IllegalStateException(
          "DynamoDB left %d of %d keys unprocessed in table %s after %d attempts"
              .formatted(unreadKeyCount, keys.size(), tableName, MAX_ATTEMPTS));
    }
    return batchRead.itemsRead();
  }

  /**
   * Retries only while keys are unprocessed. A request that fails is not retried here, since the
   * SDK has already retried it, with backoff when it was throttled.
   */
  private static Retry createRetry(Duration retryInterval) {
    return Retry.of(
        RETRY_NAME,
        RetryConfig.<Integer>custom()
            .maxAttempts(MAX_ATTEMPTS)
            .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(retryInterval))
            .retryOnResult(unreadKeyCount -> unreadKeyCount > 0)
            .consumeResultBeforeRetryAttempt(BatchItemReader::logAskingAgain)
            .retryOnException(exception -> false)
            .build());
  }

  private static void logAskingAgain(Integer attempt, Integer unreadKeyCount) {
    logger.warn(ASKING_AGAIN_FOR_UNPROCESSED_KEYS, unreadKeyCount, attempt);
  }

  private BatchGetItemRequest requestFor(List<Map<String, AttributeValue>> keys) {
    var requestedKeys = KeysAndAttributes.builder().keys(keys).consistentRead(true).build();
    return BatchGetItemRequest.builder().requestItems(Map.of(tableName, requestedKeys)).build();
  }

  private List<Map<String, AttributeValue>> unprocessedKeysOf(BatchGetItemResponse response) {
    var unprocessedKeys = response.unprocessedKeys().get(tableName);
    return isNull(unprocessedKeys) ? emptyList() : unprocessedKeys.keys();
  }

  /** One batch of keys while it is read: the keys not read yet, and the items read so far. */
  private final class BatchRead {

    private final List<Map<String, AttributeValue>> itemsReadSoFar = new ArrayList<>();
    private List<Map<String, AttributeValue>> unreadKeys;

    BatchRead(List<Map<String, AttributeValue>> keys) {
      this.unreadKeys = keys;
    }

    /** Asks for the keys not read yet, and returns how many of them DynamoDB left unprocessed. */
    int readUnreadKeys() {
      var response = client.batchGetItem(requestFor(unreadKeys));
      itemsReadSoFar.addAll(response.responses().getOrDefault(tableName, emptyList()));
      unreadKeys = unprocessedKeysOf(response);
      return unreadKeys.size();
    }

    List<Map<String, AttributeValue>> itemsRead() {
      return List.copyOf(itemsReadSoFar);
    }
  }
}

package no.unit.nva.publication.service.impl;

import static no.unit.nva.model.testing.PublicationGenerator.randomPublication;
import static no.unit.nva.publication.storage.model.DatabaseConstants.RESOURCES_TABLE_NAME;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import no.unit.nva.model.Publication;
import no.unit.nva.model.additionalidentifiers.CristinIdentifier;
import no.unit.nva.model.additionalidentifiers.SourceName;
import no.unit.nva.publication.model.business.UserInstance;
import no.unit.nva.publication.model.storage.CounterDao;
import no.unit.nva.publication.service.ResourcesLocalTest;
import nva.commons.apigateway.exceptions.BadRequestException;
import nva.commons.apigateway.exceptions.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionConflictException;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

class CounterServiceTest extends ResourcesLocalTest {

  private CounterService counterService;
  private ResourceService resourceService;
  private ExecutorService executor;

  @Override
  @BeforeEach
  public void init() {
    super.init();
    resourceService = getResourceService(client);
    counterService = new CristinIdentifierCounterService(super.client, RESOURCES_TABLE_NAME);
    executor = Executors.newFixedThreadPool(10);
  }

  @AfterEach
  void shutdownExecutor() {
    executor.shutdownNow();
  }

  @Test
  void shouldReturnDefaultCounterValueWhenCounterDoesNotExist() {
    var fetchedCounter = counterService.fetch();

    assertEquals(CounterDao.fromValue(10_000_000), fetchedCounter);
  }

  @Test
  void shouldIncreaseCounter() {
    var initialCount = counterService.next();

    assertEquals(CounterDao.fromValue(10_000_000), initialCount);

    var persistedCounter = counterService.next();

    assertEquals(CounterDao.fromValue(10_000_001), persistedCounter);

    var fetchedCounter = counterService.fetch();

    assertEquals(CounterDao.fromValue(10_000_001), fetchedCounter);
  }

  @Test
  void shouldHandOutUniqueValuesWhenCalledConcurrently() {
    var numberOfCalls = 50;

    var values =
        IntStream.range(0, numberOfCalls)
            .mapToObj(ignored -> CompletableFuture.supplyAsync(counterService::next, executor))
            .toList()
            .stream()
            .map(CompletableFuture::join)
            .map(CounterDao::value)
            .collect(Collectors.toSet());

    assertThat(values, hasSize(numberOfCalls));
    assertEquals(CounterDao.fromValue(10_000_000 + numberOfCalls - 1), counterService.fetch());
  }

  @Test
  void shouldRetryInsteadOfCreatingCounterWhenCounterIsBusy() {
    var mockedClient = mock(DynamoDbClient.class);
    when(mockedClient.updateItem(any(UpdateItemRequest.class)))
        .thenThrow(transactionConflict())
        .thenReturn(updateResponseWithValue(10_000_042));

    var counter = counterServiceWithShortRetryInterval(mockedClient).next();

    assertEquals(CounterDao.fromValue(10_000_042), counter);
    verify(mockedClient, never()).putItem(any(PutItemRequest.class));
    verify(mockedClient, never()).transactWriteItems(any(TransactWriteItemsRequest.class));
  }

  @Test
  void shouldIncrementWhenAnotherRequestCreatesTheCounterFirst() {
    var mockedClient = mock(DynamoDbClient.class);
    when(mockedClient.updateItem(any(UpdateItemRequest.class)))
        .thenThrow(conditionalCheckFailed())
        .thenReturn(updateResponseWithValue(10_000_001));
    when(mockedClient.putItem(any(PutItemRequest.class))).thenThrow(conditionalCheckFailed());

    var counter = counterServiceWithShortRetryInterval(mockedClient).next();

    assertEquals(CounterDao.fromValue(10_000_001), counter);
  }

  @Test
  void shouldFailWithoutCreatingCounterWhenCounterStaysBusy() {
    var mockedClient = mock(DynamoDbClient.class);
    when(mockedClient.updateItem(any(UpdateItemRequest.class))).thenThrow(transactionConflict());
    var service = counterServiceWithShortRetryInterval(mockedClient);

    assertThrows(TransactionConflictException.class, service::next);
    verify(mockedClient, times(5)).updateItem(any(UpdateItemRequest.class));
    verify(mockedClient, never()).putItem(any(PutItemRequest.class));
  }

  @Test
  void shouldNotCreateCounterWhenIncrementFailsForUnknownReason() {
    var mockedClient = mock(DynamoDbClient.class);
    when(mockedClient.updateItem(any(UpdateItemRequest.class)))
        .thenThrow(DynamoDbException.builder().message("Something else").build());
    var service = counterServiceWithShortRetryInterval(mockedClient);

    assertThrows(DynamoDbException.class, service::next);
    verify(mockedClient, never()).putItem(any(PutItemRequest.class));
  }

  @Test
  void shouldCreatePublicationWithSyntheticCristinIdentifier()
      throws BadRequestException, NotFoundException {
    var publication = randomPublication().copy().withAdditionalIdentifiers(Set.of()).build();
    var peristedPublication = persistPublication(publication);
    var peristedResource =
        resourceService.getResourceByIdentifier(peristedPublication.getIdentifier());

    assertTrue(peristedResource.getCristinIdentifier().isPresent());
  }

  @Test
  void shouldNotCreatePublicationWithSyntheticCristinIdentifierWhenCristinIdentifierAlreadyExists()
      throws BadRequestException, NotFoundException {
    var existingCristinIdentifier = randomCristinIdentifier();
    var publication = randomPublicationWithAdditionalIdentifier(existingCristinIdentifier);
    var peristedPublication = persistPublication(publication);
    var peristedResource =
        resourceService.getResourceByIdentifier(peristedPublication.getIdentifier());

    var additionalIdentifiers = peristedResource.getAdditionalIdentifiers();

    assertThat(additionalIdentifiers, hasSize(1));
    assertEquals(peristedResource.getCristinIdentifier().orElseThrow(), existingCristinIdentifier);
  }

  private static CounterService counterServiceWithShortRetryInterval(DynamoDbClient client) {
    return new CristinIdentifierCounterService(client, RESOURCES_TABLE_NAME, Duration.ofMillis(1));
  }

  private static TransactionConflictException transactionConflict() {
    return TransactionConflictException.builder()
        .message("Transaction is ongoing for the item")
        .build();
  }

  private static ConditionalCheckFailedException conditionalCheckFailed() {
    return ConditionalCheckFailedException.builder()
        .message("The conditional request failed")
        .build();
  }

  private static UpdateItemResponse updateResponseWithValue(int value) {
    return UpdateItemResponse.builder()
        .attributes(Map.of("value", AttributeValue.fromN(String.valueOf(value))))
        .build();
  }

  private static Publication randomPublicationWithAdditionalIdentifier(
      CristinIdentifier existingCristinIdentifier) {
    return randomPublication()
        .copy()
        .withAdditionalIdentifiers(Set.of(existingCristinIdentifier))
        .build();
  }

  private static CristinIdentifier randomCristinIdentifier() {
    return new CristinIdentifier(SourceName.fromCristin("ntnu"), "123456");
  }

  private Publication persistPublication(Publication publication) throws BadRequestException {
    return resourceService.createPublication(
        UserInstance.fromPublication(publication), publication);
  }
}

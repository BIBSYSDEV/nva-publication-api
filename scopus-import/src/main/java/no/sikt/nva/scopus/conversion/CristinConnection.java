package no.sikt.nva.scopus.conversion;

import static java.net.HttpURLConnection.HTTP_INTERNAL_ERROR;
import static java.net.HttpURLConnection.HTTP_OK;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;
import static no.sikt.nva.scopus.ScopusConstants.HTTP_CONNECT_TIMEOUT;
import static no.sikt.nva.scopus.ScopusConstants.HTTP_REQUEST_TIMEOUT;
import static nva.commons.core.attempt.Try.attempt;
import static org.apache.http.HttpHeaders.CONTENT_TYPE;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.event.RetryOnErrorEvent;
import io.github.resilience4j.retry.event.RetryOnRetryEvent;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;
import no.sikt.nva.scopus.conversion.model.cristin.CristinPerson;
import no.sikt.nva.scopus.conversion.model.cristin.SearchOrganizationResponse;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.expansion.model.cristin.CristinOrganization;
import no.unit.nva.publication.scopusmapping.domain.CristinOrganizationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import nva.commons.core.attempt.Failure;
import nva.commons.core.paths.UriWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CristinConnection {

  private static final String CRISTIN_PERSON_RESPONSE_ERROR = "Could not fetch cristin person: ";
  private static final String CRISTIN_ORGANIZATION_RESPONSE_ERROR =
      "Could not fetch cristin organization: ";
  private static final String COULD_NOT_FETCH_ORGANIZATION = "Could not fetch organization: {}";
  private static final String CRISTIN = "cristin";
  private static final String PERSON = "person";
  private static final Logger logger = LoggerFactory.getLogger(CristinConnection.class);
  private static final String API_HOST = "API_HOST";
  private static final String HTTPS_SCHEME = "https://";
  private static final String ORGANIZATION = "organization";
  private static final String APPLICATION_JSON = "application/json";
  private static final String QUERY = "query";
  private static final String RETRY_NAME = "cristinRequest";
  private static final String RETRYING_AFTER_SERVER_ERROR =
      "Retrying cristin request {} after failed attempt {}: status {}";
  private static final String RETRYING_AFTER_EXCEPTION =
      "Retrying cristin request after failed attempt {}: {}";
  private static final String GIVING_UP_CRISTIN_REQUEST =
      "Giving up cristin request after {} attempts: {}";
  private static final int MAX_ATTEMPTS = 3;
  private static final Duration DEFAULT_RETRY_INTERVAL = Duration.ofMillis(500);
  private final HttpClient httpClient;
  private final Environment environment;
  private final Retry retry;

  public CristinConnection(HttpClient httpClient, Environment environment, Duration retryInterval) {
    this.httpClient = httpClient;
    this.environment = environment;
    this.retry = createRetry(retryInterval);
  }

  @JacocoGenerated
  public CristinConnection() {
    this(
        HttpClient.newBuilder().connectTimeout(HTTP_CONNECT_TIMEOUT).build(),
        new Environment(),
        DEFAULT_RETRY_INTERVAL);
  }

  public URI cristinPersonId(CristinPersonIdentifier cristinPersonIdentifier) {
    return cristinApi().addChild(PERSON).addChild(cristinPersonIdentifier.value()).getUri();
  }

  public URI cristinOrganizationId(CristinOrganizationIdentifier cristinOrganizationIdentifier) {
    return cristinApi()
        .addChild(ORGANIZATION)
        .addChild(cristinOrganizationIdentifier.value())
        .getUri();
  }

  public Optional<CristinPerson> getCristinPersonByCristinId(URI cristinPersonId) {
    return attempt(() -> createRequest(cristinPersonId))
        .map(this::getCristinResponse)
        .map(this::getBodyFromPersonResponse)
        .map(this::getCristinPersonResponse)
        .toOptional();
  }

  public CristinOrganization fetchCristinOrganizationByCristinId(URI cristinOrgId) {
    return isNull(cristinOrgId)
        ? null
        : attempt(() -> createRequest(cristinOrgId))
            .map(this::getCristinResponse)
            .map(this::getBodyFromOrganizationResponse)
            .map(this::convertToOrganization)
            .orElse(this::loggExceptionAndReturnNull);
  }

  public Optional<CristinPerson> getCristinPersonByOrcId(String orcid) {
    return attempt(() -> createCristinPersonUri(orcid))
        .map(this::createRequest)
        .map(this::getCristinResponse)
        .map(this::getBodyFromPersonResponse)
        .map(this::getCristinPersonResponse)
        .toOptional();
  }

  public Optional<SearchOrganizationResponse> searchCristinOrganization(String organization) {
    return attempt(() -> constructSearchCristinOrganizationUri(organization))
        .map(this::createRequest)
        .map(this::getCristinResponse)
        .map(this::getBodyFromOrganizationResponse)
        .map(this::convertSearchResponseToOrganization)
        .toOptional();
  }

  private SearchOrganizationResponse convertSearchResponseToOrganization(String body)
      throws JsonProcessingException {
    return JsonUtils.singleLineObjectMapper.readValue(body, SearchOrganizationResponse.class);
  }

  private URI constructSearchCristinOrganizationUri(String organization) {
    return cristinApi().addChild(ORGANIZATION).addQueryParameter(QUERY, organization).getUri();
  }

  private URI createCristinPersonUri(String orcId) {
    return cristinApi()
        .addChild(PERSON)
        .addChild(UriWrapper.fromUri(orcId).getLastPathElement())
        .getUri();
  }

  private UriWrapper cristinApi() {
    return UriWrapper.fromUri(HTTPS_SCHEME + environment.readEnv(API_HOST)).addChild(CRISTIN);
  }

  private CristinOrganization loggExceptionAndReturnNull(Failure<CristinOrganization> failure) {
    logger.info(COULD_NOT_FETCH_ORGANIZATION, failure.getException().toString());
    return null;
  }

  private String getBodyFromOrganizationResponse(HttpResponse<String> response) {
    if (response.statusCode() != HTTP_OK) {
      logger.error(CRISTIN_ORGANIZATION_RESPONSE_ERROR + response.statusCode());
      throw new RuntimeException();
    }
    return response.body();
  }

  private CristinOrganization convertToOrganization(String body) throws JsonProcessingException {
    return JsonUtils.dtoObjectMapper.readValue(body, CristinOrganization.class);
  }

  private CristinPerson getCristinPersonResponse(String json) throws JsonProcessingException {
    return JsonUtils.singleLineObjectMapper.readValue(json, CristinPerson.class);
  }

  private String getBodyFromPersonResponse(HttpResponse<String> response) {
    if (response.statusCode() != HTTP_OK) {
      logger.error(CRISTIN_PERSON_RESPONSE_ERROR + response.statusCode());
      throw new RuntimeException();
    }
    return response.body();
  }

  private HttpResponse<String> getCristinResponse(HttpRequest httpRequest) throws Exception {
    return retry.executeCallable(() -> httpClient.send(httpRequest, BodyHandlers.ofString()));
  }

  private static Retry createRetry(Duration retryInterval) {
    var retry =
        Retry.of(
            RETRY_NAME,
            RetryConfig.<HttpResponse<String>>custom()
                .maxAttempts(MAX_ATTEMPTS)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(retryInterval))
                .retryOnResult(CristinConnection::isServerError)
                .consumeResultBeforeRetryAttempt(CristinConnection::logRetryAfterServerError)
                .retryExceptions(IOException.class)
                .ignoreExceptions(HttpTimeoutException.class)
                .build());
    retry
        .getEventPublisher()
        .onRetry(CristinConnection::logRetryAfterException)
        .onError(CristinConnection::logGivingUp);
    return retry;
  }

  private static void logRetryAfterServerError(Integer attempt, HttpResponse<String> response) {
    logger.warn(RETRYING_AFTER_SERVER_ERROR, response.uri(), attempt, response.statusCode());
  }

  private static void logRetryAfterException(RetryOnRetryEvent event) {
    if (nonNull(event.getLastThrowable())) {
      logger.warn(
          RETRYING_AFTER_EXCEPTION,
          event.getNumberOfRetryAttempts(),
          event.getLastThrowable().toString());
    }
  }

  private static void logGivingUp(RetryOnErrorEvent event) {
    logger.error(
        GIVING_UP_CRISTIN_REQUEST,
        event.getNumberOfRetryAttempts(),
        event.getLastThrowable().toString());
  }

  private static boolean isServerError(HttpResponse<String> response) {
    return response.statusCode() >= HTTP_INTERNAL_ERROR;
  }

  private HttpRequest createRequest(URI uri) {
    return HttpRequest.newBuilder()
        .headers(CONTENT_TYPE, APPLICATION_JSON)
        .uri(uri)
        .timeout(HTTP_REQUEST_TIMEOUT)
        .GET()
        .build();
  }
}

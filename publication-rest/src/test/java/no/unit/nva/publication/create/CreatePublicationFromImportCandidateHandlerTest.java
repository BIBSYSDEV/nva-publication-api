package no.unit.nva.publication.create;

import static java.net.HttpURLConnection.HTTP_BAD_GATEWAY;
import static java.net.HttpURLConnection.HTTP_CREATED;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_UNAUTHORIZED;
import static java.util.Collections.emptyList;
import static no.unit.nva.model.testing.EntityDescriptionBuilder.randomReference;
import static no.unit.nva.model.testing.ImportCandidateGenerator.randomImportCandidate;
import static no.unit.nva.model.testing.ImportCandidateGenerator.randomImportContributor;
import static no.unit.nva.model.testing.PublicationGenerator.randomContributorWithId;
import static no.unit.nva.model.testing.associatedartifacts.AssociatedArtifactsGenerator.randomInternalFile;
import static no.unit.nva.model.testing.associatedartifacts.AssociatedArtifactsGenerator.randomOpenFile;
import static no.unit.nva.publication.ImportCandidateToResourceConverter.toContributor;
import static no.unit.nva.publication.PublicationRestHandlersTestConfig.restApiMapper;
import static no.unit.nva.publication.create.CreatePublicationFromImportCandidateHandler.IMPORT_PROCESS_WENT_WRONG;
import static no.unit.nva.publication.create.CreatePublicationFromImportCandidateHandler.RESOURCE_HAS_ALREADY_BEEN_IMPORTED_ERROR_MESSAGE;
import static no.unit.nva.publication.create.CreatePublicationFromImportCandidateHandler.RESOURCE_IS_MISSING_SCOPUS_IDENTIFIER_ERROR_MESSAGE;
import static no.unit.nva.publication.create.CreatePublicationFromImportCandidateHandler.RESOURCE_IS_NOT_PUBLISHABLE;
import static no.unit.nva.publication.testing.CristinUriGenerator.randomCristinPersonUri;
import static no.unit.nva.testutils.RandomDataGenerator.randomBoolean;
import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.amazonaws.services.lambda.runtime.Context;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import no.unit.nva.api.PublicationResponse;
import no.unit.nva.clients.CustomerDto;
import no.unit.nva.identifiers.SortableIdentifier;
import no.unit.nva.importcandidate.CandidateStatus;
import no.unit.nva.importcandidate.ImportCandidate;
import no.unit.nva.importcandidate.ImportContributor;
import no.unit.nva.importcandidate.ImportEntityDescription;
import no.unit.nva.importcandidate.ImportStatusFactory;
import no.unit.nva.model.Contributor;
import no.unit.nva.model.EntityDescription;
import no.unit.nva.model.Identity;
import no.unit.nva.model.ImportSource.Source;
import no.unit.nva.model.PublicationDate;
import no.unit.nva.model.PublicationStatus;
import no.unit.nva.model.Username;
import no.unit.nva.model.additionalidentifiers.AdditionalIdentifier;
import no.unit.nva.model.additionalidentifiers.ScopusIdentifier;
import no.unit.nva.model.associatedartifacts.AssociatedArtifactList;
import no.unit.nva.model.associatedartifacts.file.File;
import no.unit.nva.model.associatedartifacts.file.InternalFile;
import no.unit.nva.model.associatedartifacts.file.OpenFile;
import no.unit.nva.model.associatedartifacts.file.PendingInternalFile;
import no.unit.nva.model.associatedartifacts.file.PendingOpenFile;
import no.unit.nva.model.associatedartifacts.file.PublisherVersion;
import no.unit.nva.model.associatedartifacts.file.UserUploadDetails;
import no.unit.nva.model.instancetypes.journal.JournalArticle;
import no.unit.nva.model.role.Role;
import no.unit.nva.model.role.RoleType;
import no.unit.nva.model.testing.ImportCandidateGenerator;
import no.unit.nva.publication.ImportCandidateToResourceConverter;
import no.unit.nva.publication.exception.TransactionFailedException;
import no.unit.nva.publication.model.business.PublishingRequestCase;
import no.unit.nva.publication.model.business.PublishingWorkflow;
import no.unit.nva.publication.model.business.Resource;
import no.unit.nva.publication.model.business.UserInstance;
import no.unit.nva.publication.model.business.publicationstate.ImportedResourceEvent;
import no.unit.nva.publication.scopusmapping.adapter.dynamodb.DynamoDbScopusMappingRepository;
import no.unit.nva.publication.scopusmapping.application.ScopusMappingService;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingConflictException;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingHistoryEntry;
import no.unit.nva.publication.scopusmapping.domain.ScopusPublicationContext;
import no.unit.nva.publication.service.ResourcesLocalTest;
import no.unit.nva.publication.service.impl.ApprovalAssignmentServiceForImportCandidateFiles;
import no.unit.nva.publication.service.impl.ApprovalAssignmentServiceForImportCandidateFiles.ApprovalAssignmentException;
import no.unit.nva.publication.service.impl.ApprovalAssignmentServiceForImportCandidateFiles.AssignmentServiceResult;
import no.unit.nva.publication.service.impl.ApprovalAssignmentServiceForImportCandidateFiles.CustomerContributorPair;
import no.unit.nva.publication.service.impl.ResourceService;
import no.unit.nva.publication.service.impl.TicketService;
import no.unit.nva.publication.testing.CristinUriGenerator;
import no.unit.nva.testutils.HandlerRequestBuilder;
import no.unit.nva.testutils.RandomDataGenerator;
import nva.commons.apigateway.AccessRight;
import nva.commons.apigateway.GatewayResponse;
import nva.commons.apigateway.exceptions.ApiGatewayException;
import nva.commons.apigateway.exceptions.NotFoundException;
import nva.commons.core.Environment;
import org.apache.hc.core5.http.ContentType;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.zalando.problem.Problem;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;

@ExtendWith(MockitoExtension.class)
class CreatePublicationFromImportCandidateHandlerTest extends ResourcesLocalTest {

  public static final String SOME_PERSISTED_BUCKET = "some-persisted-bucket";
  public static final String SOME_CANDIDATE_BUCKET = "some-candidate-bucket";
  public static final String IMPORT_CANDIDATES_TABLE = "import-candidates-table";
  public static final String ACCEPT = "Accept";
  private static final String PUBLICATIONS_TABLE = new Environment().readEnv("TABLE_NAME");
  private ByteArrayOutputStream output;
  private Context context;
  private ResourceService importCandidateService;
  private ResourceService publicationService;
  private TicketService ticketService;
  private ApprovalAssignmentServiceForImportCandidateFiles approvalService;
  private CreatePublicationFromImportCandidateHandler handler;
  private S3Client s3Client;

  private ImportCandidateHandlerConfigs configs;
  private ScopusMappingService scopusMappingService;

  @BeforeEach
  public void setUp(@Mock Context context, @Mock S3Client s3Client)
      throws ApprovalAssignmentException {
    this.s3Client = s3Client;
    super.init(IMPORT_CANDIDATES_TABLE, PUBLICATIONS_TABLE);
    importCandidateService = getResourceService(client, IMPORT_CANDIDATES_TABLE);
    publicationService = getResourceService(client, PUBLICATIONS_TABLE);
    this.ticketService = getTicketService();
    this.context = context;
    output = new ByteArrayOutputStream();
    scopusMappingService = scopusMappingServiceForTable(IMPORT_CANDIDATES_TABLE);
    configs =
        new ImportCandidateHandlerConfigs(
            SOME_PERSISTED_BUCKET,
            SOME_CANDIDATE_BUCKET,
            importCandidateService,
            publicationService,
            ticketService,
            s3Client,
            scopusMappingService);
    this.approvalService = mock(ApprovalAssignmentServiceForImportCandidateFiles.class);
    lenient()
        .when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(AssignmentServiceResult.noApprovalNeeded(randomCustomer(randomUri(), true)));
    handler =
        new CreatePublicationFromImportCandidateHandler(
            configs, new Environment(), ticketService, approvalService);
  }

  @Test
  void shouldReturnPublicationResponseWhenPublicationHasBeenCreated()
      throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var publication =
        publicationService.getPublicationByIdentifier(getBodyObject(response).getIdentifier());
    var updatedImportCandidate =
        importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());

    assertThat(
        updatedImportCandidate.getImportStatus().candidateStatus(),
        is(equalTo(CandidateStatus.IMPORTED)));
    assertThat(publication.getStatus(), is(equalTo(PublicationStatus.PUBLISHED)));
  }

  @Test
  void shouldCreatePublicationWithValuesFromRequestBodyAndNotPersistedImportCandidate()
      throws NotFoundException, IOException {
    var persistedImportCandidate = createPersistedImportCandidate();
    var importCandidateRequestBody =
        persistedImportCandidate.copy().withAssociatedArtifacts(List.of()).build();
    var request = createRequest(importCandidateRequestBody);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var publication =
        publicationService.getPublicationByIdentifier(getBodyObject(response).getIdentifier());
    var updatedImportCandidate =
        importCandidateService.getImportCandidateByIdentifier(
            persistedImportCandidate.getIdentifier());

    assertThat(
        updatedImportCandidate.getAssociatedArtifacts(),
        is(equalTo(persistedImportCandidate.getAssociatedArtifacts())));
    assertThat(
        publication.getAssociatedArtifacts(),
        is(equalTo(importCandidateRequestBody.getAssociatedArtifacts())));
  }

  @Test
  void shouldCopyAssociatedResourceFiles() throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var request = createRequest(importCandidate);
    var artifactId =
        ((File) importCandidate.getAssociatedArtifacts().stream().findFirst().orElseThrow())
            .getIdentifier()
            .toString();

    handler.handleRequest(request, output, context);

    verify(s3Client, atLeastOnce())
        .copyObject(
            CopyObjectRequest.builder()
                .sourceBucket(SOME_CANDIDATE_BUCKET)
                .sourceKey(artifactId)
                .destinationBucket(SOME_PERSISTED_BUCKET)
                .destinationKey(artifactId)
                .build());
  }

  @Test
  void shouldNotUpdateImportCandidateWhenPublicationTransactionFails(
      @Mock ResourceService resourceService) throws IOException, ApiGatewayException {

    publicationService = resourceService;
    configs =
        new ImportCandidateHandlerConfigs(
            SOME_PERSISTED_BUCKET,
            SOME_CANDIDATE_BUCKET,
            importCandidateService,
            publicationService,
            ticketService,
            s3Client,
            scopusMappingService);
    handler =
        new CreatePublicationFromImportCandidateHandler(
            configs, new Environment(), ticketService, approvalService);
    when(publicationService.importResourceAndUpdateImportCandidateStatus(
            any(), any(), any(), any(), any(), any()))
        .thenThrow(new TransactionFailedException(new Exception()));
    var importCandidate = createPersistedImportCandidate();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);
    var notUpdatedImportCandidate =
        importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());

    assertThat(response.getStatusCode(), is(equalTo(HTTP_BAD_GATEWAY)));
    assertThat(
        notUpdatedImportCandidate.getImportStatus().candidateStatus(),
        is(equalTo(CandidateStatus.NOT_IMPORTED)));
    assertThat(
        response.getBodyObject(Problem.class).getDetail(),
        containsString(IMPORT_PROCESS_WENT_WRONG));
  }

  @Test
  void shouldReturnNotFoundWhenImportCandidateStatusUpdateFailsDueToMissingCandidate(
      @Mock ResourceService resourceService) throws IOException, ApiGatewayException {
    var importCandidate = createPersistedImportCandidate();
    final var request = createRequest(importCandidate);

    configs =
        new ImportCandidateHandlerConfigs(
            SOME_PERSISTED_BUCKET,
            SOME_CANDIDATE_BUCKET,
            importCandidateService,
            resourceService,
            ticketService,
            s3Client,
            scopusMappingService);
    handler =
        new CreatePublicationFromImportCandidateHandler(
            configs, new Environment(), ticketService, approvalService);
    when(resourceService.importResourceAndUpdateImportCandidateStatus(
            any(), any(), any(), any(), any(), any()))
        .thenThrow(new NotFoundException("Import candidate not found"));

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(response.getStatusCode(), is(equalTo(HTTP_NOT_FOUND)));
  }

  @Test
  void shouldReturnNotFoundWhenImportCandidateIsDoesNotExist() throws IOException {
    var importCandidate = randomImportCandidate();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(response.getStatusCode(), is(equalTo(HTTP_NOT_FOUND)));
  }

  @Test
  void shouldReturnUnauthorizedWhenUserHasNoValidAccessRights()
      throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var request = createRequestWithoutAccessRights(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(response.getStatusCode(), is(equalTo(HTTP_UNAUTHORIZED)));
  }

  @Test
  void shouldReturnBadRequestWhenImportCandidateHasStatusImported()
      throws IOException, NotFoundException {
    var importCandidate = createImportedPersistedImportCandidate();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(
        response.getBodyObject(Problem.class).getDetail(),
        containsString(RESOURCE_HAS_ALREADY_BEEN_IMPORTED_ERROR_MESSAGE));
  }

  @Test
  void shouldReturnBadRequestWhenImportCandidateIsMissingScopusIdentifier()
      throws IOException, NotFoundException {
    var importCandidate = randomImportCandidateWithoutScopusId();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(
        response.getBodyObject(Problem.class).getDetail(),
        containsString(RESOURCE_IS_MISSING_SCOPUS_IDENTIFIER_ERROR_MESSAGE));
  }

  @Test
  void shouldCreateNvaResourceBasedOnUserInput() throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var userInputContributor = randomContributorWithId(randomUri());
    var userInput = importCandidateWithContributors(importCandidate, userInputContributor);
    var request = createRequest(userInput, importCandidate.getIdentifier());
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var publication =
        publicationService.getPublicationByIdentifier(getBodyObject(response).getIdentifier());

    var expectedContributor =
        new Contributor.Builder()
            .withCorrespondingAuthor(userInputContributor.correspondingAuthor())
            .withSequence(1)
            .withIdentity(userInputContributor.identity())
            .withAffiliations(userInputContributor.affiliations())
            .withRole(userInputContributor.role())
            .build();
    assertEquals(expectedContributor, publication.getContributors().getFirst());
  }

  private CreatePublicationRequest importCandidateWithContributors(
      ImportCandidate importCandidate, Contributor... userInputContributor) {
    var currentEntityDescription = importCandidate.getEntityDescription();
    var entityDescription =
        convertToEntityDescription(userInputContributor, currentEntityDescription);
    var createPublicationRequest = createPublicationRequestFromImportCandidate(importCandidate);
    createPublicationRequest.setEntityDescription(entityDescription);
    return createPublicationRequest;
  }

  private static EntityDescription convertToEntityDescription(
      Contributor[] userInputContributor, ImportEntityDescription currentEntityDescription) {
    return new EntityDescription.Builder()
        .withMainTitle(currentEntityDescription.mainTitle())
        .withLanguage(currentEntityDescription.language())
        .withPublicationDate(currentEntityDescription.publicationDate())
        .withContributors(Arrays.asList(userInputContributor))
        .withAbstract(currentEntityDescription.mainAbstract())
        .withAlternativeAbstracts(currentEntityDescription.alternativeAbstracts())
        .withTags(currentEntityDescription.tags().stream().toList())
        .withDescription(currentEntityDescription.description())
        .withReference(currentEntityDescription.reference())
        .build();
  }

  @Test
  void shouldOnlyCopyFilesThatWhereKeptByImporter() throws NotFoundException, IOException {
    var fileKeptByImporter = randomInternalFile();
    var fileNotKeptByImporter = randomInternalFile();
    var fileAddedByImporter = randomInternalFile();
    var importCandidateAssociatedArtifactList =
        new AssociatedArtifactList(fileKeptByImporter, fileNotKeptByImporter);
    var importCandidate = createPersistedImportCandidate(importCandidateAssociatedArtifactList);
    var userInput =
        importCandidate
            .copy()
            .withAssociatedArtifacts(
                new AssociatedArtifactList(fileKeptByImporter, fileAddedByImporter))
            .build();
    var request = createRequest(userInput);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        publicationService.getResourceByIdentifier(getBodyObject(response).getIdentifier());
    assertTrue(resource.getFileByIdentifier(fileKeptByImporter.getIdentifier()).isPresent());
    assertTrue(resource.getFileByIdentifier(fileAddedByImporter.getIdentifier()).isPresent());
    assertTrue(resource.getFileByIdentifier(fileNotKeptByImporter.getIdentifier()).isEmpty());
    verify(s3Client, atLeastOnce())
        .copyObject(
            CopyObjectRequest.builder()
                .sourceBucket(SOME_CANDIDATE_BUCKET)
                .sourceKey(fileKeptByImporter.getIdentifier().toString())
                .destinationBucket(SOME_PERSISTED_BUCKET)
                .destinationKey(fileKeptByImporter.getIdentifier().toString())
                .build());
    verify(s3Client, never())
        .copyObject(
            CopyObjectRequest.builder()
                .sourceBucket(SOME_CANDIDATE_BUCKET)
                .sourceKey(fileNotKeptByImporter.getIdentifier().toString())
                .destinationBucket(SOME_PERSISTED_BUCKET)
                .destinationKey(fileNotKeptByImporter.getIdentifier().toString())
                .build());
  }

  @Test
  void shouldThrowBadRequestExceptionWhenTryingToImportCandideWithoutTitle()
      throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var userInput =
        importCandidate
            .copy()
            .withEntityDescription(
                randomImportEntityDescriptionWithoutMainTitle(List.of(randomImportContributor())))
            .build();
    var request = createRequest(userInput);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, Problem.class);

    assertThat(
        response.getBodyObject(Problem.class).getDetail(),
        containsString(RESOURCE_IS_NOT_PUBLISHABLE));
  }

  @Test
  void publishedDateShouldBeSetToTimeWhenPublicationEntersDatabase()
      throws NotFoundException, IOException {
    var importCandidate = createPersistedImportCandidate();
    var request = createRequest(importCandidate);
    final var start = Instant.now();
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var publication =
        publicationService.getPublicationByIdentifier(getBodyObject(response).getIdentifier());
    assertThat(publication.getCreatedDate(), is(equalTo(publication.getPublishedDate())));
    assertThat(publication.getCreatedDate(), is(equalTo(publication.getModifiedDate())));
    assertThat(publication.getCreatedDate(), is(greaterThan(start)));
  }

  @Test
  void shouldSaveTheCristinPersonTheCuratorChoseAsTheMappingOfTheScopusAuthor()
      throws NotFoundException, IOException {
    var auid = randomNumericIdentifier();
    var sequenceNumberInScopus = 2;
    var otherContributor = createImportContributorWithAuid(randomNumericIdentifier(), 1);
    var contributorWithAuid = createImportContributorWithAuid(auid, sequenceNumberInScopus);
    var importCandidate =
        createPersistedImportCandidate(List.of(otherContributor, contributorWithAuid));
    var cristinPerson = randomNumericIdentifier();
    var correctedContributor =
        updateContributorWithCristinId(
            toContributor(contributorWithAuid), cristinPersonUri(cristinPerson));
    var userInput =
        importCandidateWithContributors(
            importCandidate, withSequence(correctedContributor, sequenceNumberInScopus - 1));
    var curatorUsername = randomString();

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier(), curatorUsername),
        output,
        context);

    Assertions.assertThat(
            scopusMappingService.findAuthorMappingHistory(new ScopusAuthorIdentifier(auid)))
        .singleElement()
        .extracting(
            entry -> entry.mapping().cristinPersonIdentifier().value(),
            entry -> entry.mapping().version().updatedBy(),
            ScopusMappingHistoryEntry::publicationContext)
        .containsExactly(
            cristinPerson,
            curatorUsername,
            new ScopusPublicationContext(extractScopusId(importCandidate), sequenceNumberInScopus));
  }

  @Test
  void shouldSaveANewVersionWhenTheScopusAuthorIsAlreadyMapped()
      throws NotFoundException, IOException, ScopusMappingConflictException {
    var auid = randomNumericIdentifier();
    var earlierCristinPerson = randomNumericIdentifier();
    scopusMappingService.saveAuthorMapping(
        new ScopusAuthorIdentifier(auid),
        new CristinPersonIdentifier(earlierCristinPerson),
        new ScopusPublicationContext(randomString(), 1),
        randomString(),
        Optional.empty());
    var contributorWithAuid = createImportContributorWithAuid(auid, 1);
    var importCandidate = createPersistedImportCandidate(List.of(contributorWithAuid));
    var cristinPerson = randomNumericIdentifier();
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            updateContributorWithCristinId(
                toContributor(contributorWithAuid), cristinPersonUri(cristinPerson)));

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    Assertions.assertThat(
            scopusMappingService.findAuthorMappingHistory(new ScopusAuthorIdentifier(auid)))
        .extracting(
            entry -> entry.mapping().cristinPersonIdentifier().value(),
            entry -> entry.mapping().version().revision())
        .containsExactly(tuple(earlierCristinPerson, 1), tuple(cristinPerson, 2));
  }

  @Test
  void shouldSaveAMappingForEachScopusAuthorTheCuratorCorrected()
      throws NotFoundException, IOException {
    var firstAuid = randomNumericIdentifier();
    var secondAuid = randomNumericIdentifier();
    var firstContributor = createImportContributorWithAuid(firstAuid, 1);
    var secondContributor = createImportContributorWithAuid(secondAuid, 2);
    var importCandidate =
        createPersistedImportCandidate(List.of(firstContributor, secondContributor));
    var firstCristinPerson = randomNumericIdentifier();
    var secondCristinPerson = randomNumericIdentifier();
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            updateContributorWithCristinId(
                toContributor(firstContributor), cristinPersonUri(firstCristinPerson)),
            updateContributorWithCristinId(
                toContributor(secondContributor), cristinPersonUri(secondCristinPerson)));

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    Assertions.assertThat(
            scopusMappingService
                .findCurrentMappings(
                    List.of(
                        new ScopusAuthorIdentifier(firstAuid),
                        new ScopusAuthorIdentifier(secondAuid)),
                    emptyList())
                .authorMappings()
                .values())
        .extracting(
            mapping -> mapping.scopusAuthorIdentifier().value(),
            mapping -> mapping.cristinPersonIdentifier().value())
        .containsExactlyInAnyOrder(
            tuple(firstAuid, firstCristinPerson), tuple(secondAuid, secondCristinPerson));
  }

  @Test
  void shouldSaveNoMappingWhenTheCuratorKeepsOrRemovesTheCristinPerson()
      throws NotFoundException, IOException {
    var keptAuid = randomNumericIdentifier();
    var removedAuid = randomNumericIdentifier();
    var keptContributor = createImportContributorWithAuid(keptAuid, randomCristinPersonUri(), 1);
    var removedContributor =
        createImportContributorWithAuid(removedAuid, randomCristinPersonUri(), 2);
    var importCandidate =
        createPersistedImportCandidate(List.of(keptContributor, removedContributor));
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            toContributor(keptContributor),
            updateContributorWithCristinId(toContributor(removedContributor), null));

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    Assertions.assertThat(response.getStatusCode()).isEqualTo(HTTP_CREATED);
    Assertions.assertThat(
            scopusMappingService
                .findCurrentMappings(
                    List.of(
                        new ScopusAuthorIdentifier(keptAuid),
                        new ScopusAuthorIdentifier(removedAuid)),
                    emptyList())
                .authorMappings())
        .isEmpty();
  }

  @Test
  void shouldImportWhenAContributorWithoutScopusAuthorGetsACristinPerson()
      throws NotFoundException, IOException {
    var contributorWithoutAuid =
        new ImportContributor(
            new Identity.Builder().withName(randomString()).build(),
            emptyList(),
            new RoleType(Role.CREATOR),
            1,
            false);
    var importCandidate = createPersistedImportCandidate(List.of(contributorWithoutAuid));
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            updateContributorWithCristinId(
                toContributor(contributorWithoutAuid), randomCristinPersonUri()));

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    Assertions.assertThat(response.getStatusCode()).isEqualTo(HTTP_CREATED);
  }

  @Test
  void shouldSaveTheOtherCorrectionsWhenOneHasIdentifiersThatAreNotNumbers()
      throws NotFoundException, IOException {
    var auid = randomNumericIdentifier();
    var contributor = createImportContributorWithAuid(auid, 1);
    var contributorWithTextAuid = createImportContributorWithAuid(randomString(), 2);
    var contributorGettingTextCristinId =
        createImportContributorWithAuid(randomNumericIdentifier(), 3);
    var importCandidate =
        createPersistedImportCandidate(
            List.of(contributor, contributorWithTextAuid, contributorGettingTextCristinId));
    var cristinPerson = randomNumericIdentifier();
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            updateContributorWithCristinId(
                toContributor(contributor), cristinPersonUri(cristinPerson)),
            updateContributorWithCristinId(
                toContributor(contributorWithTextAuid), randomCristinPersonUri()),
            updateContributorWithCristinId(
                toContributor(contributorGettingTextCristinId), cristinPersonUri(randomString())));

    handler.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    Assertions.assertThat(
            scopusMappingService.findAuthorMappingHistory(new ScopusAuthorIdentifier(auid)))
        .singleElement()
        .extracting(entry -> entry.mapping().cristinPersonIdentifier().value())
        .isEqualTo(cristinPerson);
  }

  @Test
  void shouldImportEvenWhenTheMappingsCannotBeRead() throws NotFoundException, IOException {
    var handlerWithoutMappingTable =
        new CreatePublicationFromImportCandidateHandler(
            new ImportCandidateHandlerConfigs(
                SOME_PERSISTED_BUCKET,
                SOME_CANDIDATE_BUCKET,
                importCandidateService,
                publicationService,
                ticketService,
                s3Client,
                scopusMappingServiceForTable("missing-table")),
            new Environment(),
            ticketService,
            approvalService);
    var contributorWithAuid = createImportContributorWithAuid(randomNumericIdentifier(), 1);
    var importCandidate = createPersistedImportCandidate(List.of(contributorWithAuid));
    var userInput =
        importCandidateWithContributors(
            importCandidate,
            updateContributorWithCristinId(
                toContributor(contributorWithAuid), randomCristinPersonUri()));

    handlerWithoutMappingTable.handleRequest(
        createRequest(userInput, importCandidate.getIdentifier()), output, context);

    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    Assertions.assertThat(response.getStatusCode()).isEqualTo(HTTP_CREATED);
  }

  @Test
  void shouldSetResourceEventWhenCreatingPublicationFromImportingCandidate()
      throws IOException, NotFoundException {
    var importCandidate = createPersistedImportCandidate();
    var request = createRequest(importCandidate);
    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    var resourceEvent = (ImportedResourceEvent) resource.getResourceEvent();

    assertEquals(Source.SCOPUS, resourceEvent.importSource().getSource());
  }

  @Test
  void shouldPersistPublishingRequestWhenImportingCandidateWithFilesAndCustomerRequiresApproval()
      throws IOException, ApprovalAssignmentException {
    var candidate = randomImportCandidate();
    var file = randomOpenFile();
    candidate.setAssociatedArtifacts(new AssociatedArtifactList(List.of(file)));
    var customerRequiringApproval = randomUri();
    candidate.setAssociatedCustomers(List.of(customerRequiringApproval));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    var request = createRequest(importCandidate);

    when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(
            AssignmentServiceResult.customerFound(
                new CustomerContributorPair(
                    randomCustomer(customerRequiringApproval, false),
                    randomContributorWithId(randomUri()))));

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    var publishingRequest =
        (PublishingRequestCase)
            publicationService.fetchAllTicketsForResource(resource).findFirst().orElseThrow();

    var fileFromApproval =
        publishingRequest.getFilesForApproval().stream().findFirst().orElseThrow();

    assertThat(fileFromApproval.getIdentifier(), is(equalTo(file.getIdentifier())));
    assertInstanceOf(PendingOpenFile.class, fileFromApproval);
    assertInstanceOf(
        PendingOpenFile.class, resource.getFileByIdentifier(file.getIdentifier()).orElseThrow());
  }

  @Test
  void shouldSetFileOwnerToCustomerOwningTicketWhenCustomerRequiresApproval()
      throws IOException, ApprovalAssignmentException {
    var candidate = randomImportCandidate();
    var file = randomOpenFile();
    candidate.setAssociatedArtifacts(new AssociatedArtifactList(List.of(file)));
    var customerRequiringApproval = randomUri();
    candidate.setAssociatedCustomers(List.of(customerRequiringApproval));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    var request = createRequest(importCandidate);

    var customerDto = randomCustomer(customerRequiringApproval, false);
    when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(
            AssignmentServiceResult.customerFound(
                new CustomerContributorPair(customerDto, randomContributorWithId(randomUri()))));

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    var publishingRequest =
        (PublishingRequestCase)
            publicationService.fetchAllTicketsForResource(resource).findFirst().orElseThrow();

    assertEquals(customerDto.cristinId(), publishingRequest.getOwnerAffiliation());
    resource
        .getFileEntries()
        .forEach(fileEntry -> {
          assertEquals(customerDto.cristinId(), fileEntry.getOwnerAffiliation());
        });
  }

  @Test
  void
      shouldImportFileAsInternalFileWhenImportingCandidateWithFilesAndNoneOfCustomerRequiresApproval()
          throws IOException, ApprovalAssignmentException {
    var candidate = randomImportCandidate();
    var file = randomOpenFile();
    candidate.setAssociatedArtifacts(new AssociatedArtifactList(List.of(file)));
    var customerAllowingPublishing = randomUri();
    candidate.setAssociatedCustomers(List.of(customerAllowingPublishing));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    var request = createRequest(importCandidate);

    when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(
            AssignmentServiceResult.noApprovalNeeded(
                randomCustomer(customerAllowingPublishing, true)));

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    assertTrue(publicationService.fetchAllTicketsForResource(resource).toList().isEmpty());
    assertInstanceOf(
        InternalFile.class, resource.getFileByIdentifier(file.getIdentifier()).orElseThrow());
  }

  @Test
  void shouldSetCustomerAsFileOwnerWhenCustomerDoesNotRequiresApproval()
      throws IOException, ApprovalAssignmentException {
    var candidate = randomImportCandidate();
    var file = randomOpenFile();
    candidate.setAssociatedArtifacts(new AssociatedArtifactList(List.of(file)));
    var customerAllowingPublishing = randomUri();
    candidate.setAssociatedCustomers(List.of(customerAllowingPublishing));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    var request = createRequest(importCandidate);

    var customerDto = randomCustomer(customerAllowingPublishing, true);
    when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(AssignmentServiceResult.noApprovalNeeded(customerDto));

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);
    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    resource
        .getFileEntries()
        .forEach(fileEntry -> {
          assertEquals(customerDto.cristinId(), fileEntry.getOwnerAffiliation());
        });
  }

  @Test
  void
      shouldImportFileAsPendingInternalFileWhenImportingImportCandidateWithInternalFileAndCustomerRequiresApproval()
          throws IOException, ApprovalAssignmentException {
    var file = randomInternalFile();
    var request = createImportCandidateRequestWithFile(file);

    handler.handleRequest(request, output, context);
    var response = GatewayResponse.fromOutputStream(output, PublicationResponse.class);

    var resource =
        Resource.resourceQueryObject(getBodyObject(response).getIdentifier())
            .fetch(publicationService)
            .orElseThrow();

    assertInstanceOf(
        PendingInternalFile.class,
        resource.getFileByIdentifier(file.getIdentifier()).orElseThrow());
  }

  private InputStream createImportCandidateRequestWithFile(File file)
      throws JsonProcessingException, ApprovalAssignmentException {
    var candidate = randomImportCandidate();
    candidate.setAssociatedArtifacts(new AssociatedArtifactList(List.of(file)));
    var customerRequiringApproval = randomUri();
    candidate.setAssociatedCustomers(List.of(customerRequiringApproval));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    var request = createRequest(importCandidate);

    var customerDto = randomCustomer(customerRequiringApproval, false);
    when(approvalService.determineCustomerResponsibleForApproval(any(), any()))
        .thenReturn(
            AssignmentServiceResult.customerFound(
                new CustomerContributorPair(customerDto, randomContributorWithId(randomUri()))));
    return request;
  }

  private static PublicationResponse getBodyObject(GatewayResponse<PublicationResponse> response)
      throws JsonProcessingException {
    return response.getBodyObject(PublicationResponse.class);
  }

  private String extractScopusId(ImportCandidate importCandidate) {
    return importCandidate.getAdditionalIdentifiers().stream()
        .filter(ScopusIdentifier.class::isInstance)
        .map(ScopusIdentifier.class::cast)
        .map(ScopusIdentifier::value)
        .findFirst()
        .orElseThrow();
  }

  private ScopusMappingService scopusMappingServiceForTable(String tableName) {
    return new ScopusMappingService(
        new DynamoDbScopusMappingRepository(client, tableName), Clock.systemUTC());
  }

  private static String randomNumericIdentifier() {
    return String.valueOf(randomInteger(Integer.MAX_VALUE - 1) + 1);
  }

  private static URI cristinPersonUri(String cristinPersonIdentifier) {
    return CristinUriGenerator.cristinPersonUri(randomUri(), cristinPersonIdentifier);
  }

  private static Contributor withSequence(Contributor contributor, int sequence) {
    return new Contributor(
        contributor.identity(),
        contributor.affiliations(),
        contributor.role(),
        sequence,
        contributor.correspondingAuthor());
  }

  private Contributor updateContributorWithCristinId(
      Contributor contributorWithAuid, URI cristinId) {
    var identityWithCristinId =
        new Identity.Builder()
            .withId(cristinId)
            .withAdditionalIdentifiers(contributorWithAuid.identity().getAdditionalIdentifiers())
            .withName(randomString())
            .build();
    return new Contributor(
        identityWithCristinId,
        emptyList(),
        new RoleType(Role.CREATOR),
        contributorWithAuid.sequence(),
        false);
  }

  private ImportContributor createImportContributorWithAuid(String auid, int sequence) {
    return createImportContributorWithAuid(auid, null, sequence);
  }

  private ImportContributor createImportContributorWithAuid(
      String auid, URI cristinId, int sequence) {
    return new ImportContributor(
        identityWithAuid(auid, cristinId),
        emptyList(),
        new RoleType(Role.CREATOR),
        sequence,
        false);
  }

  private Identity identityWithAuid(String auid, URI cristinId) {
    return new Identity.Builder()
        .withId(cristinId)
        .withName(randomString())
        .withAdditionalIdentifiers(List.of(additionalIdentifierFromAuid(auid)))
        .build();
  }

  private AdditionalIdentifier additionalIdentifierFromAuid(String auid) {
    return new AdditionalIdentifier("scopus-auid", auid);
  }

  private OpenFile randomFile() {
    return new OpenFile(
        UUID.randomUUID(),
        randomString(),
        "pdf",
        12312L,
        null,
        PublisherVersion.ACCEPTED_VERSION,
        null,
        null,
        null,
        null,
        new UserUploadDetails(randomPerson(), null));
  }

  private ImportCandidate randomImportCandidateWithoutScopusId() throws NotFoundException {
    var candidate = randomImportCandidate();
    candidate.setAdditionalIdentifiers(Set.of());
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    return importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());
  }

  private ImportCandidate createImportedPersistedImportCandidate() throws NotFoundException {
    var candidate = randomImportCandidate();
    candidate.setImportStatus(
        ImportStatusFactory.createImported(randomString(), SortableIdentifier.next()));
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    return importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());
  }

  private ImportCandidate createPersistedImportCandidate(List<ImportContributor> contributors)
      throws NotFoundException {
    var candidate = ImportCandidateGenerator.randomImportCandidate(contributors);
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    return importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());
  }

  private ImportCandidate createPersistedImportCandidate() throws NotFoundException {
    var candidate = randomImportCandidate();
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    return importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());
  }

  private ImportCandidate createPersistedImportCandidate(AssociatedArtifactList associatedArtifacts)
      throws NotFoundException {
    var candidate = randomImportCandidate();
    candidate.setAssociatedArtifacts(associatedArtifacts);
    var importCandidate = importCandidateService.persistImportCandidate(candidate);
    return importCandidateService.getImportCandidateByIdentifier(importCandidate.getIdentifier());
  }

  private Username randomPerson() {
    return new Username(randomInteger().toString() + "@" + randomString());
  }

  private InputStream createRequestWithoutAccessRights(ImportCandidate importCandidate)
      throws JsonProcessingException {
    var jsonBody = createPublicationRequestFromImportCandidate(importCandidate);
    var headers = Map.of(ACCEPT, ContentType.APPLICATION_JSON.getMimeType());
    return new HandlerRequestBuilder<CreatePublicationRequest>(restApiMapper)
        .withHeaders(headers)
        .withBody(jsonBody)
        .withCurrentCustomer(randomUri())
        .build();
  }

  private InputStream createRequest(ImportCandidate importCandidate)
      throws JsonProcessingException {
    var requestBody = createPublicationRequestFromImportCandidate(importCandidate);
    return createRequest(requestBody, importCandidate.getIdentifier());
  }

  private static InputStream createRequest(
      CreatePublicationRequest requestBody, SortableIdentifier identifier)
      throws JsonProcessingException {
    return createRequest(requestBody, identifier, randomString());
  }

  private static InputStream createRequest(
      CreatePublicationRequest requestBody, SortableIdentifier identifier, String username)
      throws JsonProcessingException {
    var headers = Map.of(ACCEPT, ContentType.APPLICATION_JSON.getMimeType());
    var user = UserInstance.create(randomString(), randomUri());
    return new HandlerRequestBuilder<CreatePublicationRequest>(restApiMapper)
        .withHeaders(headers)
        .withPathParameters(Map.of("importCandidateIdentifier", identifier.toString()))
        .withUserName(username)
        .withBody(requestBody)
        .withCurrentCustomer(user.getCustomerId())
        .withAccessRights(user.getCustomerId(), AccessRight.MANAGE_IMPORT)
        .withTopLevelCristinOrgId(randomUri())
        .withPersonCristinId(randomUri())
        .build();
  }

  private static CreatePublicationRequest createPublicationRequestFromImportCandidate(
      ImportCandidate importCandidate) {
    var request = new CreatePublicationRequest();
    request.setEntityDescription(
        ImportCandidateToResourceConverter.toEntityDescription(importCandidate));
    request.setAdditionalIdentifiers(importCandidate.getAdditionalIdentifiers());
    request.setAssociatedArtifacts(importCandidate.getAssociatedArtifacts());
    return request;
  }

  private CustomerDto randomCustomer(URI customerId, boolean autoPublishScopusImportFiles) {
    return new CustomerDto(
        customerId,
        UUID.randomUUID(),
        randomString(),
        randomString(),
        randomString(),
        RandomDataGenerator.randomUri(),
        PublishingWorkflow.REGISTRATOR_PUBLISHES_METADATA_ONLY.getValue(),
        randomBoolean(),
        randomBoolean(),
        randomBoolean(),
        emptyList(),
        new CustomerDto.RightsRetentionStrategy(randomString(), RandomDataGenerator.randomUri()),
        autoPublishScopusImportFiles,
        randomString());
  }

  private ImportEntityDescription randomImportEntityDescriptionWithoutMainTitle(
      List<ImportContributor> contributors) {
    return new ImportEntityDescription(
        null,
        RandomDataGenerator.randomUri(),
        new PublicationDate.Builder().withYear("2020").build(),
        contributors,
        randomString(),
        Collections.emptyMap(),
        emptyList(),
        randomString(),
        randomReference(JournalArticle.class));
  }
}

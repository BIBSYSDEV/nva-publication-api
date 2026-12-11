package no.sikt.nva.scopus.conversion;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static java.net.HttpURLConnection.HTTP_BAD_REQUEST;
import static java.net.HttpURLConnection.HTTP_OK;
import static no.sikt.nva.scopus.conversion.ContributorExtractor.SCOPUS_AUID;
import static no.sikt.nva.scopus.utils.CristinGenerator.generateCristinOrganizationWithCountry;
import static no.sikt.nva.scopus.utils.ScopusTestUtils.randomCustomer;
import static no.sikt.nva.scopus.utils.ScopusTestUtils.randomNumericIdentifier;
import static no.unit.nva.publication.testing.http.RandomPersonServiceResponse.randomUri;
import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static nva.commons.core.attempt.Try.attempt;
import static org.apache.http.HttpHeaders.CONTENT_TYPE;
import static org.hamcrest.CoreMatchers.startsWith;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.emptyIterable;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.core.StringContains.containsString;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import no.scopus.generated.AffiliationTp;
import no.scopus.generated.AuthorGroupTp;
import no.scopus.generated.AuthorTp;
import no.scopus.generated.CorrespondenceTp;
import no.scopus.generated.DocTp;
import no.scopus.generated.OrganizationTp;
import no.scopus.generated.PersonalnameType;
import no.sikt.nva.scopus.conversion.ContributorExtractor.ContributorsOrganizationsWrapper;
import no.sikt.nva.scopus.conversion.model.cristin.CristinPerson;
import no.sikt.nva.scopus.conversion.model.cristin.SearchOrganizationResponse;
import no.sikt.nva.scopus.conversion.model.cristin.TypedValue;
import no.sikt.nva.scopus.utils.CristinGenerator;
import no.sikt.nva.scopus.utils.FakeScopusMappingRepository;
import no.sikt.nva.scopus.utils.ScopusGenerator;
import no.unit.nva.clients.CustomerList;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.expansion.model.cristin.CristinOrganization;
import no.unit.nva.importcandidate.Affiliation;
import no.unit.nva.importcandidate.ImportContributor;
import no.unit.nva.model.ContributorVerificationStatus;
import no.unit.nva.model.Corporation;
import no.unit.nva.model.Organization;
import no.unit.nva.model.additionalidentifiers.AdditionalIdentifier;
import no.unit.nva.publication.scopusmapping.application.ScopusMappingService;
import no.unit.nva.publication.scopusmapping.domain.ScopusAffiliationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorIdentifier;
import no.unit.nva.stubs.WiremockHttpClient;
import nva.commons.core.Environment;
import nva.commons.core.SingletonCollector;
import nva.commons.core.StringUtils;
import nva.commons.core.paths.UriWrapper;
import nva.commons.logutils.LogRecorder;
import org.assertj.core.api.Assertions;
import org.hamcrest.Matchers;
import org.hamcrest.core.IsEqual;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@WireMockTest(httpsEnabled = true)
public class ContributorExtractorTest {

  private static final String ORCID_HOST_NAME = "orcid.org";
  private static final String USA = "United States of America";
  private static final String ENGLISH_ORGANIZATION_NAME = "Department of justice";
  private static final String CRISTIN_PERSON = "/cristin/person/";
  private static final String THREE_PARAMS_PATTERN = "/%s/%s/%s";
  private static final String APPLICATION_JSON = "application/json";
  private static final String QUERY = "query";
  private static final String CUSTOMERS = "/customers";
  private static final String CRISTIN = "cristin";
  private static final String ORGANIZATION = "organization";
  private static final String TWO_PARAMS_PATTERN = "/%s/%s";

  private CristinConnection cristinConnection;
  private FakeScopusMappingRepository scopusMappingRepository;
  private URI cristinOrganisationIdFromFetchOrganisationResponse;

  @BeforeEach
  void init(WireMockRuntimeInfo wireMockRuntimeInfo) {
    cristinOrganisationIdFromFetchOrganisationResponse = randomUri();

    var httpClient = WiremockHttpClient.create();
    var environment = createEnvironment(wireMockRuntimeInfo);

    cristinConnection = new CristinConnection(httpClient, environment, Duration.ofMillis(1));
    scopusMappingRepository = new FakeScopusMappingRepository();
  }

  @Test
  void
      shouldCreateContributorWithoutOrganizationWhenAuthorTpIsNorwegianContributorWithoutAffiliation() {
    var generator = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1);
    var document = generator.getDocument();
    var authorTp = getFirstAuthor(document);

    mockCristinPersonWithoutAffiliation(authorTp);

    var corporations =
        getCorporations(contributorExtractorFromDocument().generateContributors(document));

    assertThat(corporations, is(emptyIterable()));
  }

  @Test
  void
      shouldCreateContributorWithoutCorporationWhenAuthorTpIsNorwegianContributorWithOtherNorwegianInstitution()
          throws JsonProcessingException {
    var generator = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1);
    var document = generator.getDocument();
    var authorTp = getFirstAuthor(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockCristinPersonWithoutAffiliation(authorTp);
    mockOtherCristinOrganization(authorGroupTp);

    var corporations =
        getCorporations(contributorExtractorFromDocument().generateContributors(document));

    assertThat(corporations, is(emptyIterable()));
  }

  @Test
  void
      shouldCreateContributorWithAffiliationWhenAuthorTpIsNorwegianContributorWithNorwegianInstitution()
          throws JsonProcessingException {
    var generator = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1);
    var document = generator.getDocument();
    var authorTp = getFirstAuthor(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockCristinPersonWithoutAffiliation(authorTp);
    mockNorwegianCristinOrganization(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    assertThat(contributor.affiliations(), hasSize(1));
  }

  @Test
  void
      shouldCreateContributorWithoutAffiliationWhenAuthorTpIsNorwegianContributorWithoutAffiliationFromCristin() {
    var document = new ScopusGenerator().createWithNumberOfContributorsFromCollaborationTp(1);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockCristinOrganizationBadRequest(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    assertThat(contributor.affiliations(), is(emptyIterable()));
  }

  @Test
  void
      shouldCreateContributorWithAffiliationFromCristinWhenCreatingContributorFromCollaborationTp() {
    var document = new ScopusGenerator().createWithNumberOfContributorsFromCollaborationTp(1);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockMappedCristinAffiliation(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    var id =
        ((Organization)
                contributor.affiliations().stream().toList().getFirst().targetOrganization())
            .getId();
    assertThat(id, is(equalTo(cristinOrganisationIdFromFetchOrganisationResponse)));
  }

  @Test
  void shouldCreateContributorByFetchingCristinPersonByOrcIdWhenAuthorHasNoMapping() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var orcId = getOrcidFromScopusDocument(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    var expectedContributorName = mockCristinPersonByOrcId(orcId);
    mockMappedCristinAffiliation(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    assertThat(contributor.identity().getName(), is(equalTo(expectedContributorName)));
  }

  @Test
  void shouldPreserveAuidWhenConvertingToNvaContributor() {
    var auid = randomNumericIdentifier();
    var expectedAdditionalIdentifier = new AdditionalIdentifier(SCOPUS_AUID, auid);
    var document =
        ScopusGenerator.createWithOneAuthorGroupAndAffiliation(createAuthorWithAuid(auid, "NO"))
            .getDocument();
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockMappedCristinAffiliation(authorGroupTp);

    var nvaContributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().getFirst();

    assertThat(
        nvaContributor.identity().getAdditionalIdentifiers(),
        hasItem(expectedAdditionalIdentifier));
  }

  @Test
  void shouldPreserveAuidEvenWhenReplacingWithCristinContributor() {
    var auid = randomNumericIdentifier();
    var expectedAdditionalIdentifier = new AdditionalIdentifier(SCOPUS_AUID, auid);
    var document =
        ScopusGenerator.createWithOneAuthorGroupAndAffiliation(createAuthorWithAuid(auid, USA))
            .getDocument();
    var authorTp = getFirstAuthor(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockCristinPersonWithoutAffiliation(authorTp);
    mockMappedCristinAffiliation(authorGroupTp);

    var nvaContributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().getFirst();

    assertThat(
        nvaContributor.identity().getAdditionalIdentifiers(),
        hasItem(expectedAdditionalIdentifier));
  }

  @Test
  void shouldCreateContributorFromAuthorTypeWhenBadResponseFromCristinAndNoOrcId() {
    var authorTp = createRandomAuthorTp();
    var document = ScopusGenerator.createWithSingleContributorFromAuthorTp(authorTp).getDocument();
    var authorGroupTp = getAuthorGroup(document).getFirst();

    mockCristinOrganizationBadRequest(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    assertThat(contributor.identity().getId(), is(nullValue()));
  }

  @Test
  void shouldExtractOrcIdFromXmlWhenCristinPersonIsPresentButIsMissingOrcId() {
    var authorTp = createRandomAuthorTp();
    var orcIdFromXml = randomString();
    authorTp.setOrcid(orcIdFromXml);
    var document = ScopusGenerator.createWithSingleContributorFromAuthorTp(authorTp).getDocument();

    mockCristinPersonWithoutOrcId(authorTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    var expectedOrcId = UriWrapper.fromHost(ORCID_HOST_NAME).addChild(orcIdFromXml).toString();

    assertThat(contributor.identity().getOrcId(), is(equalTo(expectedOrcId)));
  }

  @Test
  void shouldSetOrcIdToNullWhenMissingBothInXmlAndCristinPerson() {
    var authorTp = createRandomAuthorTp();
    var document = ScopusGenerator.createWithSingleContributorFromAuthorTp(authorTp).getDocument();

    mockCristinPersonWithoutOrcId(authorTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    assertThat(contributor.identity().getOrcId(), is(nullValue()));
  }

  @Test
  void
      shouldUseActiveAffiliationsOnlyWhenCreatingOrganizationsForContributorWhenFetchingCristinPerson() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var authorTp = getFirstAuthor(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    var cristinPerson = mockCristinPersonWithSingleActiveAffiliation(authorTp);
    mockMappedCristinAffiliation(authorGroupTp);

    var corporations =
        getCorporations(contributorExtractorFromDocument().generateContributors(document));

    var expectedAffiliations =
        cristinPerson.getAffiliations().stream()
            .filter(no.sikt.nva.scopus.conversion.model.cristin.Affiliation::isActive)
            .toList();
    var actualOrganization = (Organization) corporations.getFirst();

    assertThat(corporations.size(), is(equalTo(expectedAffiliations.size())));
    assertThat(
        actualOrganization.getId(), is(equalTo(expectedAffiliations.getFirst().getOrganization())));
  }

  @Test
  void shouldReplaceContributorIdentityWithCristinDataVerifiedByAuthorId() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var authorTp = getFirstAuthor(document);
    var authorGroupTp = getAuthorGroup(document).getFirst();

    var cristinPerson = mockCristinPersonWithSingleActiveAffiliation(authorTp);
    mockMappedCristinAffiliation(authorGroupTp);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().getFirst();

    assertThatContributorHasCorrectCristinPersonData(contributor, Map.of(cristinPerson, authorTp));
  }

  @Test
  void shouldExtractAuthorOrcidAndSequenceNumber() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(3).getDocument();
    var authors =
        getAuthorGroup(document).stream()
            .flatMap(group -> group.getAuthorOrCollaboration().stream())
            .filter(AuthorTp.class::isInstance)
            .map(AuthorTp.class::cast)
            .toList();

    getAuthorGroup(document).forEach(this::mockMappedCristinAffiliation);

    var contributors =
        contributorExtractorFromDocument().generateContributors(document).contributors();

    authors.forEach(author -> {
      var matchingContributor =
          contributors.stream()
              .filter(contributor -> contributor.sequence() == Integer.parseInt(author.getSeq()))
              .findFirst()
              .orElseThrow();

      var orcid = getOrcid(author);
      if (StringUtils.isNotBlank(orcid)) {
        assertThat(matchingContributor.identity().getOrcId(), is(equalTo(orcid)));
      }
      assertThat(matchingContributor.sequence(), is(equalTo(Integer.parseInt(author.getSeq()))));
    });
  }

  @Test
  void shouldExtractCorrespondingAuthor() {
    var generator = new ScopusGenerator();
    var authors = keepOnlyTheAuthors(generator);
    var correspondingAuthorTp = authors.getFirst();
    generator.setCorrespondence(correspondingAuthorTp);

    var document = generator.getDocument();

    getAuthorGroup(document).forEach(this::mockMappedCristinAffiliation);

    var contributors =
        contributorExtractorFromDocument().generateContributors(document).contributors();

    var correspondingContributor =
        contributors.stream()
            .filter(ImportContributor::correspondingAuthor)
            .findFirst()
            .orElseThrow(() -> new AssertionError("No corresponding author found"));

    assertThat(
        correspondingContributor.identity().getName(),
        startsWith(correspondingAuthorTp.getGivenName()));
    assertThat(correspondingContributor.correspondingAuthor(), is(true));
  }

  @Test
  void shouldLookUpEveryAuthorAndAffiliationOfARecordInOneCall() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(3).getDocument();
    var authorGroups = getAuthorGroup(document);
    authorGroups.forEach(this::mockMappedCristinAffiliation);

    contributorExtractorFromDocument().generateContributors(document);

    var expectedAuthors =
        authorGroups.stream()
            .flatMap(group -> group.getAuthorOrCollaboration().stream())
            .map(AuthorTp.class::cast)
            .map(author -> new ScopusAuthorIdentifier(author.getAuid()))
            .toList();
    var expectedAffiliations =
        authorGroups.stream()
            .map(group -> new ScopusAffiliationIdentifier(group.getAffiliation().getAfid()))
            .toList();
    Assertions.assertThat(scopusMappingRepository.lookups())
        .singleElement()
        .satisfies(lookup -> {
          Assertions.assertThat(lookup.scopusAuthorIdentifiers())
              .containsExactlyInAnyOrderElementsOf(expectedAuthors);
          Assertions.assertThat(lookup.scopusAffiliationIdentifiers())
              .containsExactlyInAnyOrderElementsOf(expectedAffiliations);
        });
  }

  @Test
  void shouldUseTheInstitutionWhenTheAffiliationIsMappedAtInstitutionLevel()
      throws JsonProcessingException {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var authorGroupTp = getAuthorGroup(document).getFirst();
    var institution = randomCristinInstitutionIdentifier();
    var institutionId =
        UriWrapper.fromUri(THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, institution))
            .getUri();
    scopusMappingRepository.addAffiliationMapping(
        authorGroupTp.getAffiliation().getAfid(), institution);
    var cristinInstitution =
        new CristinOrganization(
            institutionId,
            randomUri(),
            randomString(),
            Collections.emptyList(),
            "NO",
            Map.of("nb", randomString()));
    mockGetCristinOrganizationApiCall(
        institution, CristinGenerator.convertOrganizationToJson(cristinInstitution));

    var result = contributorExtractorFromDocument().generateContributors(document);

    Assertions.assertThat(result.topLevelOrgs()).containsExactly(institutionId);
    Assertions.assertThat(getCorporations(result))
        .singleElement()
        .isInstanceOfSatisfying(
            Organization.class,
            organization -> Assertions.assertThat(organization.getId()).isEqualTo(institutionId));
  }

  @Test
  void shouldTreatScopusIdentifiersThatAreNotNumbersAsUnmapped() {
    var nonNumericAuid = "auid-" + randomString();
    var document =
        ScopusGenerator.createWithOneAuthorGroupAndAffiliation(
                createAuthorWithAuid(nonNumericAuid, "NO"))
            .getDocument();
    var logRecorder = LogRecorder.forClass(ScopusRecordMappings.class);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    Assertions.assertThat(contributor.identity().getId()).isNull();
    Assertions.assertThat(scopusMappingRepository.lookups())
        .singleElement()
        .satisfies(lookup -> Assertions.assertThat(lookup.scopusAuthorIdentifiers()).isEmpty());
    Assertions.assertThat(logRecorder.messages())
        .anySatisfy(message -> Assertions.assertThat(message).contains(nonNumericAuid));
  }

  @Test
  void shouldFailTheRecordWhenTheMappingLookupFails() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var lookupFailure = new IllegalStateException(randomString());
    scopusMappingRepository.failEveryLookupWith(lookupFailure);

    var contributorExtractor = contributorExtractorFromDocument();

    Assertions.assertThatThrownBy(() -> contributorExtractor.generateContributors(document))
        .isSameAs(lookupFailure);
  }

  @Test
  void
      shouldCreateContributorAffiliationSearchingOrganizationNameWhenAffiliationHasNoMappingAndWhenCreatingFromAuthorTp() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var institutionName = getOrganizationName(document);

    var organization = mockSearchOrganizationByNameResponse(institutionName);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    var id =
        ((Organization)
                contributor.affiliations().stream().toList().getFirst().targetOrganization())
            .getId();
    assertThat(id, is(equalTo(organization.id())));
  }

  @Test
  void
      shouldCreateContributorAffiliationSearchingAuthorGroupCountryWhenAffiliationHasNoMappingAndSearchingInstitutionByName() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var authorGroupTp = getAuthorGroup(document).getFirst();
    var affiliationCountry = authorGroupTp.getAffiliation().getCountry();

    var orgName = getOrganizationName(document);
    mockSearchOrganizationEmptyResponse(orgName);
    var organization = mockSearchOrganizationByNameResponse(affiliationCountry);

    var contributor =
        contributorExtractorFromDocument().generateContributors(document).contributors().stream()
            .collect(SingletonCollector.collect());

    var id =
        ((Organization)
                contributor.affiliations().stream().toList().getFirst().targetOrganization())
            .getId();
    assertThat(id, is(equalTo(organization.id())));
  }

  @Test
  void shouldThrowIllegalArgumentExceptionWhenAuthorOrCollaborationIsUnknownType() {
    var document = ScopusGenerator.createWithNumberOfContributorsFromAuthorTp(1).getDocument();
    var authorGroupTp = getAuthorGroup(document).getFirst();

    authorGroupTp.getAuthorOrCollaboration().clear();
    authorGroupTp.getAuthorOrCollaboration().add(new Object());

    mockMappedCristinAffiliation(authorGroupTp);

    assertThrows(
        IllegalArgumentException.class,
        () ->
            contributorExtractorFromDocument()
                .generateContributors(getCorrespondence(document), getAuthorGroup(document)));
  }

  @Test
  void shouldDeduplicateContributorsByOrcidAcrossMultipleAuthorGroups() {
    var sharedOrcid = randomString();
    var sharedAuid = randomNumericIdentifier();

    var authorGroup1 = createAuthorGroupWithAuthor(sharedAuid, sharedOrcid, "NO");
    var authorGroup2 = createAuthorGroupWithAuthor(sharedAuid, sharedOrcid, "SE");

    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondenceTps = List.<CorrespondenceTp>of();
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var result =
        contributorExtractorFromDocument().generateContributors(correspondenceTps, authorGroupTps);

    assertThat(result.contributors(), hasSize(1));

    var contributor = result.contributors().getFirst();
    assertThat(contributor.identity().getOrcId(), containsString(sharedOrcid));

    assertThat(contributor.affiliations().size(), is(2));
  }

  @Test
  void shouldDeduplicateContributorsBySequenceNumberWhenNoOrcid() {
    var sharedAuid = randomNumericIdentifier();
    var sequenceNumber = "1";

    var author1 = createAuthorWithoutOrcid(sharedAuid, sequenceNumber);
    var author2 = createAuthorWithoutOrcid(sharedAuid, sequenceNumber);

    var authorGroup1 = createAuthorGroupWithCustomAuthor(author1, "NO");
    var authorGroup2 = createAuthorGroupWithCustomAuthor(author2, "SE");

    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondenceTps = List.<CorrespondenceTp>of();
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var result =
        contributorExtractorFromDocument().generateContributors(correspondenceTps, authorGroupTps);

    assertThat(result.contributors(), hasSize(1));

    var contributor = result.contributors().getFirst();
    assertThat(contributor.sequence(), is(Integer.parseInt(sequenceNumber)));

    assertThat(contributor.affiliations().size(), is(2));
  }

  @Test
  void shouldNotMergeAffiliationsWhenContributorHasCristinId() {
    var sharedOrcid = randomString();
    var sharedAuid = randomNumericIdentifier();

    var authorGroup1 = createAuthorGroupWithAuthor(sharedAuid, sharedOrcid, "NO");
    var authorGroup2 = createAuthorGroupWithAuthor(sharedAuid, sharedOrcid, "SE");

    var firstAuthor = (AuthorTp) authorGroup1.getAuthorOrCollaboration().getFirst();

    mockCristinPersonWithSingleActiveAffiliation(firstAuthor);
    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondenceTps = List.<CorrespondenceTp>of();
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var corporations =
        getCorporations(
            contributorExtractorFromDocument()
                .generateContributors(correspondenceTps, authorGroupTps));

    assertThat(corporations, hasSize(1));
  }

  @Test
  void shouldMergeAffiliationsOnlyForNonCristinContributors() {
    var sharedAuid = randomNumericIdentifier();
    var sequenceNumber = "1";

    var author1 = createAuthorWithoutOrcid(sharedAuid, sequenceNumber);
    var author2 = createAuthorWithoutOrcid(sharedAuid, sequenceNumber);

    var authorGroup1 = createAuthorGroupWithCustomAuthor(author1, "NO");
    var authorGroup2 = createAuthorGroupWithCustomAuthor(author2, "SE");

    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondenceTps = List.<CorrespondenceTp>of();
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var result =
        contributorExtractorFromDocument().generateContributors(correspondenceTps, authorGroupTps);

    var contributor = result.contributors().getFirst();

    assertThat(contributor.identity().getId(), is(nullValue()));

    assertThat(contributor.affiliations().size(), is(2));
  }

  @Test
  void
      shouldDeduplicateContributorWhenContributorIsPresentInMultipleAuthorGroupsAndCorrespondence() {
    var contributorScopusIdentifier = randomNumericIdentifier();

    var givenName = randomString();
    var surname = randomString();
    var orcId = randomString();
    var author1 = createAuthorWithNameAndId(contributorScopusIdentifier, givenName, surname);
    var author2 =
        createAuthorWithNameAndIdAndOrcId(contributorScopusIdentifier, orcId, givenName, surname);

    var authorGroup1 = createAuthorGroupWithCustomAuthor(author1, randomString());
    var authorGroup2 = createAuthorGroupWithCustomAuthor(author2, randomString());

    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondence = new CorrespondenceTp();
    correspondence.setAffiliation(randomAffiliation(randomString()));
    correspondence.setPerson(personalnameType(givenName, surname));
    var correspondenceTps = List.of(correspondence);
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var contributors =
        contributorExtractorFromDocument()
            .generateContributors(correspondenceTps, authorGroupTps)
            .contributors();

    assertThat(contributors.size(), is(1));
  }

  @Test
  void shouldKeepOrcIdWhenDeduplicatingContributorAndOnlyOneHasOrcId() {
    var contributorScopusIdentifier = randomNumericIdentifier();

    var givenName = randomString();
    var surname = randomString();
    var orcId = randomString();
    var author1 = createAuthorWithNameAndId(contributorScopusIdentifier, givenName, surname);
    var author2 =
        createAuthorWithNameAndIdAndOrcId(contributorScopusIdentifier, orcId, givenName, surname);

    var authorGroup1 = createAuthorGroupWithCustomAuthor(author1, randomString());
    var authorGroup2 = createAuthorGroupWithCustomAuthor(author2, randomString());

    mockMappedCristinAffiliation(authorGroup1);
    mockMappedCristinAffiliation(authorGroup2);

    var correspondence = new CorrespondenceTp();
    correspondence.setAffiliation(randomAffiliation(randomString()));
    correspondence.setPerson(personalnameType(givenName, surname));
    var correspondenceTps = List.of(correspondence);
    var authorGroupTps = List.of(authorGroup1, authorGroup2);

    var contributors =
        contributorExtractorFromDocument()
            .generateContributors(correspondenceTps, authorGroupTps)
            .contributors();

    assertThat(contributors.size(), is(1));
  }

  private List<Corporation> getCorporations(ContributorsOrganizationsWrapper wrapper) {
    return wrapper.contributors().stream()
        .map(ImportContributor::affiliations)
        .flatMap(Collection::stream)
        .map(Affiliation::targetOrganization)
        .filter(Objects::nonNull)
        .toList();
  }

  public static PersonalnameType personalnameType(String givenName, String surname) {
    var personalNameType = new PersonalnameType();
    personalNameType.setGivenName(givenName);
    personalNameType.setSurname(surname);
    return personalNameType;
  }

  private static String getOrcid(AuthorTp author) {
    return author.getOrcid().contains(ORCID_HOST_NAME)
        ? author.getOrcid()
        : UriWrapper.fromHost(ORCID_HOST_NAME).addChild(author.getOrcid()).toString();
  }

  private static String getOrganizationName(DocTp document) {
    return document
        .getItem()
        .getItem()
        .getBibrecord()
        .getHead()
        .getAuthorGroup()
        .getFirst()
        .getAffiliation()
        .getOrganization()
        .getFirst()
        .getContent()
        .getFirst()
        .toString();
  }

  private static List<no.sikt.nva.scopus.conversion.model.cristin.Affiliation>
      getActiveAffiliations(CristinPerson expectedCristinPerson) {
    return expectedCristinPerson.getAffiliations().stream()
        .filter(no.sikt.nva.scopus.conversion.model.cristin.Affiliation::isActive)
        .toList();
  }

  private static AuthorTp getFirstAuthor(DocTp document) {
    return (AuthorTp)
        document
            .getItem()
            .getItem()
            .getBibrecord()
            .getHead()
            .getAuthorGroup()
            .getFirst()
            .getAuthorOrCollaboration()
            .getFirst();
  }

  private static String getOrcidFromScopusDocument(DocTp document) {
    return getFirstAuthor(document).getOrcid();
  }

  private static List<AuthorGroupTp> getAuthorGroup(DocTp document) {
    return document.getItem().getItem().getBibrecord().getHead().getAuthorGroup();
  }

  private static List<CorrespondenceTp> getCorrespondence(DocTp document) {
    return document.getItem().getItem().getBibrecord().getHead().getCorrespondence();
  }

  private static AuthorTp createRandomAuthorTp() {
    var authorTp = new AuthorTp();
    authorTp.setAuid(randomNumericIdentifier());
    authorTp.setSeq(String.valueOf(1));
    var personalnameType = personalnameType(randomString(), randomString());
    authorTp.setPreferredName(personalnameType);
    authorTp.setIndexedName(personalnameType.getIndexedName());
    authorTp.setGivenName(personalnameType.getGivenName());
    authorTp.setSurname(personalnameType.getSurname());
    return authorTp;
  }

  private CristinOrganization mockSearchOrganizationByNameResponse(String organizationName) {
    var organization =
        new CristinOrganization(
            randomUri(),
            randomUri(),
            randomString(),
            List.of(),
            randomString(),
            Map.of(randomString(), organizationName));
    var responseBody = new SearchOrganizationResponse(List.of(organization), 1).toJsonString();
    stubFor(
        WireMock.get(urlPathEqualTo("/cristin/organization"))
            .withHeader("Content-Type", WireMock.equalTo("application/json"))
            .withQueryParam("query", WireMock.equalTo(organizationName))
            .willReturn(aResponse().withBody(responseBody).withStatus(HTTP_OK)));
    mockCustomerListResponse(organization.id());
    return organization;
  }

  private void mockSearchOrganizationEmptyResponse(String organizationName) {
    var responseBody = new SearchOrganizationResponse(List.of(), 0).toJsonString();
    stubFor(
        WireMock.get(urlPathEqualTo("/cristin/organization"))
            .withHeader("Content-Type", WireMock.equalTo("application/json"))
            .withQueryParam("query", WireMock.equalTo(organizationName))
            .willReturn(aResponse().withBody(responseBody).withStatus(HTTP_OK)));
  }

  private void assertThatContributorHasCorrectCristinPersonData(
      ImportContributor contributor, Map<CristinPerson, AuthorTp> cristinPersonsAndAuthors) {
    var actualCristinId = contributor.identity().getId();
    assertThat(actualCristinId, hasProperty("path", containsString("/cristin/person")));
    var expectedCristinPerson =
        getPersonByCristinNumber(cristinPersonsAndAuthors.keySet(), actualCristinId).orElseThrow();
    var expectedName = calculateExpectedNameFromCristinPerson(expectedCristinPerson);

    assertThat(contributor.identity().getName(), is(IsEqual.equalTo(expectedName)));

    assertThat(
        contributor.affiliations().stream()
            .map(Affiliation::targetOrganization)
            .filter(Objects::nonNull)
            .toList(),
        hasSize(getActiveAffiliations(expectedCristinPerson).size()));

    assertThat(
        contributor.identity().getVerificationStatus(),
        anyOf(
            IsEqual.equalTo(ContributorVerificationStatus.VERIFIED),
            IsEqual.equalTo(ContributorVerificationStatus.NOT_VERIFIED)));

    var actualOrganizationFromAffiliation =
        contributor.affiliations().stream()
            .map(Affiliation::targetOrganization)
            .filter(Objects::nonNull)
            .map(Organization.class::cast)
            .map(Organization::getId)
            .collect(Collectors.toList());
    var expectedOrganizationFromAffiliation =
        expectedCristinPerson.getAffiliations().stream()
            .filter(no.sikt.nva.scopus.conversion.model.cristin.Affiliation::isActive)
            .map(no.sikt.nva.scopus.conversion.model.cristin.Affiliation::getOrganization)
            .toList();

    assertThat(
        actualOrganizationFromAffiliation,
        containsInAnyOrder(
            expectedOrganizationFromAffiliation.stream()
                .map(Matchers::equalTo)
                .collect(Collectors.toList())));
  }

  private String calculateExpectedNameFromCristinPerson(CristinPerson cristinPerson) {
    return cristinPerson.getNames().stream()
            .filter(this::isFirstName)
            .findFirst()
            .map(TypedValue::getValue)
            .orElse(StringUtils.EMPTY_STRING)
        + StringUtils.SPACE
        + cristinPerson.getNames().stream()
            .filter(this::isSurname)
            .findFirst()
            .map(TypedValue::getValue)
            .orElse(StringUtils.EMPTY_STRING);
  }

  private boolean isFirstName(TypedValue typedValue) {
    return ContributorExtractor.FIRST_NAME_CRISTIN_FIELD_NAME.equals(typedValue.getType());
  }

  private List<AuthorTp> keepOnlyTheAuthors(ScopusGenerator generator) {
    return keepOnlyTheCollaborationsAndAuthors(generator).stream()
        .filter(this::isAuthorTp)
        .map(author -> (AuthorTp) author)
        .collect(Collectors.toList());
  }

  private boolean isAuthorTp(Object object) {
    return object instanceof AuthorTp;
  }

  private List<Object> keepOnlyTheCollaborationsAndAuthors(ScopusGenerator generator) {
    return generator
        .getDocument()
        .getItem()
        .getItem()
        .getBibrecord()
        .getHead()
        .getAuthorGroup()
        .stream()
        .map(AuthorGroupTp::getAuthorOrCollaboration)
        .flatMap(Collection::stream)
        .collect(Collectors.toList());
  }

  private boolean isSurname(TypedValue nameType) {
    return ContributorExtractor.LAST_NAME_CRISTIN_FIELD_NAME.equals(nameType.getType());
  }

  private Optional<CristinPerson> getPersonByCristinNumber(
      Collection<CristinPerson> cristinCristinPeople, URI cristinId) {
    return cristinCristinPeople.stream()
        .filter(person -> cristinId.equals(person.getId()))
        .findFirst();
  }

  private Environment createEnvironment(WireMockRuntimeInfo wireMockRuntimeInfo) {
    var environment = mock(Environment.class);
    var baseUrl = wireMockRuntimeInfo.getHttpsBaseUrl().replace("https://", "");
    when(environment.readEnv("API_HOST")).thenReturn(baseUrl);
    return environment;
  }

  private static String randomCristinInstitutionIdentifier() {
    return "%d.0.0.0".formatted(randomInteger(10_000) + 1);
  }

  private static String randomCristinUnitIdentifier() {
    return "%d.%d.%d.0"
        .formatted(randomInteger(10_000) + 1, randomInteger(100) + 1, randomInteger(100));
  }

  private String mapAffiliationToRandomCristinUnit(AuthorGroupTp authorGroupTp) {
    var cristinUnitIdentifier = randomCristinUnitIdentifier();
    scopusMappingRepository.addAffiliationMapping(
        authorGroupTp.getAffiliation().getAfid(), cristinUnitIdentifier);
    return cristinUnitIdentifier;
  }

  private String mapAuthorToRandomCristinPerson(AuthorTp authorTp) {
    var cristinPersonIdentifier = randomNumericIdentifier();
    scopusMappingRepository.addAuthorMapping(authorTp.getAuid(), cristinPersonIdentifier);
    return cristinPersonIdentifier;
  }

  private void mockMappedCristinAffiliation(AuthorGroupTp authorGroupTp) {
    var cristinUnitIdentifier = mapAffiliationToRandomCristinUnit(authorGroupTp);
    generateCristinOrganizationResponse(cristinUnitIdentifier, authorGroupTp);
  }

  private void mockNorwegianCristinOrganization(AuthorGroupTp authorGroupTp)
      throws JsonProcessingException {
    var cristinOrgId = mapAffiliationToRandomCristinUnit(authorGroupTp);

    var cristinOrgUri =
        UriWrapper.fromUri(THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, cristinOrgId))
            .getUri();
    var cristinOrg = generateCristinOrganizationWithCountry("NO");
    var organization = CristinGenerator.convertOrganizationToJson(cristinOrg);
    mockGetCristinOrganizationApiCall(cristinOrgId, organization);
    mockSearchCristinOrganizationApiCall(cristinOrg, organization);
    mockCustomerListResponse(cristinOrgUri);
  }

  private void mockOtherCristinOrganization(AuthorGroupTp authorGroupTp)
      throws JsonProcessingException {
    var cristinOrgId = mapAffiliationToRandomCristinUnit(authorGroupTp);

    var cristinOrgUri =
        UriWrapper.fromUri(THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, cristinOrgId))
            .getUri();
    var cristinOrg = CristinGenerator.generateOtherCristinOrganization(cristinOrgUri);
    mockGetCristinOrganizationApiCall(
        cristinOrgId, CristinGenerator.convertOrganizationToJson(cristinOrg));
    mockCustomerListResponse(cristinOrgUri);
  }

  private void generateCristinOrganizationResponse(
      String cristinOrganizationId, AuthorGroupTp authorGroupTp) {
    var cristinOrgUri =
        UriWrapper.fromUri(
                THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, cristinOrganizationId))
            .getUri();
    cristinOrganisationIdFromFetchOrganisationResponse = cristinOrgUri;
    var country = authorGroupTp.getAffiliation().getCountry();
    var cristinOrganization = CristinGenerator.generateCristinOrganization(cristinOrgUri, country);
    var organization =
        attempt(() -> CristinGenerator.convertOrganizationToJson(cristinOrganization))
            .orElseThrow();
    mockGetCristinOrganizationApiCall(cristinOrganizationId, organization);
    mockSearchCristinOrganizationApiCall(cristinOrganization, country);
    mockCustomerListResponse(cristinOrgUri);
  }

  private void mockGetCristinOrganizationApiCall(String cristinId, String organization) {
    stubFor(
        WireMock.get(
                urlPathEqualTo(THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, cristinId)))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(aResponse().withBody(organization).withStatus(HTTP_OK)));
  }

  private void mockSearchCristinOrganizationApiCall(
      CristinOrganization cristinOrganization, String countryName) {
    var responseBody =
        new SearchOrganizationResponse(List.of(cristinOrganization), 1).toJsonString();
    stubFor(
        WireMock.get(urlPathEqualTo(TWO_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION)))
            .withQueryParam(QUERY, WireMock.equalTo(countryName))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(aResponse().withBody(responseBody).withStatus(HTTP_OK)));
  }

  private void mockCristinOrganizationBadRequest(AuthorGroupTp authorGroupTp) {
    var cristinOrgId = mapAffiliationToRandomCristinUnit(authorGroupTp);
    stubFor(
        WireMock.get(
                urlPathEqualTo(THREE_PARAMS_PATTERN.formatted(CRISTIN, ORGANIZATION, cristinOrgId)))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(aResponse().withStatus(HTTP_BAD_REQUEST)));
  }

  private void mockCustomerListResponse(URI cristinOrganizationId) {
    var customerList = new CustomerList(List.of(randomCustomer(cristinOrganizationId)));
    var responseBody =
        attempt(() -> JsonUtils.dtoObjectMapper.writeValueAsString(customerList)).orElseThrow();
    stubFor(
        WireMock.get(urlPathEqualTo(CUSTOMERS))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(aResponse().withBody(responseBody).withStatus(HTTP_OK)));
  }

  private void mockGetCristinPersonApiCall(String cristinId, String response) {
    stubFor(
        WireMock.get(urlPathEqualTo(CRISTIN_PERSON + cristinId))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(aResponse().withBody(response).withStatus(HTTP_OK)));
  }

  private void mockCristinPersonWithoutAffiliation(AuthorTp authorTp) {
    var cristinId = mapAuthorToRandomCristinPerson(authorTp);
    var cristinPerson =
        CristinGenerator.generateCristinPersonWithoutAffiliations(
            UriWrapper.fromUri(CRISTIN_PERSON).addChild(cristinId).getUri(),
            randomString(),
            randomString());

    mockGetCristinPersonApiCall(cristinId, CristinGenerator.convertPersonToJson(cristinPerson));
  }

  private void mockCristinPersonWithoutOrcId(AuthorTp authorTp) {
    var cristinId = mapAuthorToRandomCristinPerson(authorTp);
    var cristinPerson =
        CristinGenerator.generateCristinPersonWithoutOrcId(
            UriWrapper.fromUri(CRISTIN_PERSON).addChild(cristinId).getUri(),
            randomString(),
            randomString());

    mockGetCristinPersonApiCall(cristinId, CristinGenerator.convertPersonToJson(cristinPerson));
  }

  private CristinPerson mockCristinPersonWithSingleActiveAffiliation(AuthorTp authorTp) {
    var cristinId = mapAuthorToRandomCristinPerson(authorTp);
    var cristinPerson =
        CristinGenerator.generateCristinPersonWithSingleActiveAffiliation(
            UriWrapper.fromUri(CRISTIN_PERSON).addChild(cristinId).getUri(),
            randomString(),
            randomString());

    mockGetCristinPersonApiCall(cristinId, CristinGenerator.convertPersonToJson(cristinPerson));

    return cristinPerson;
  }

  private String mockCristinPersonByOrcId(String orcId) {
    var firstname = randomString();
    var surname = randomString();
    var cristinPerson = CristinGenerator.generateCristinPerson(randomUri(), firstname, surname);

    stubFor(
        WireMock.get(
                urlPathEqualTo(CRISTIN_PERSON + UriWrapper.fromUri(orcId).getLastPathElement()))
            .withHeader(CONTENT_TYPE, WireMock.equalTo(APPLICATION_JSON))
            .willReturn(
                aResponse()
                    .withBody(CristinGenerator.convertPersonToJson(cristinPerson))
                    .withStatus(HTTP_OK)));

    return "%s %s".formatted(firstname, surname);
  }

  private AuthorGroupTp createAuthorWithAuid(String auid, String country) {
    var authorTp = new AuthorTp();
    authorTp.setAuid(auid);
    authorTp.setSurname(randomString());
    authorTp.setGivenName(randomString());
    authorTp.setIndexedName(randomString());
    authorTp.setSeq("1");

    var affiliationTp = randomAffiliation(country);
    var organizationTp = new OrganizationTp();
    organizationTp.getContent().add(ENGLISH_ORGANIZATION_NAME);
    affiliationTp.getOrganization().add(organizationTp);

    var authorGp = new AuthorGroupTp();
    authorGp.setAffiliation(affiliationTp);
    authorGp.getAuthorOrCollaboration().add(authorTp);
    return authorGp;
  }

  private AuthorGroupTp createAuthorGroupWithAuthor(String auid, String orcid, String country) {
    var authorTp = new AuthorTp();
    authorTp.setAuid(auid);
    authorTp.setOrcid(orcid);
    authorTp.setSurname(randomString());
    authorTp.setGivenName(randomString());
    authorTp.setIndexedName(randomString());
    authorTp.setSeq("1");

    var affiliationTp = randomAffiliation(country);
    var organizationTp = new OrganizationTp();
    organizationTp.getContent().add(randomString());
    affiliationTp.getOrganization().add(organizationTp);

    var authorGp = new AuthorGroupTp();
    authorGp.setAffiliation(affiliationTp);
    authorGp.getAuthorOrCollaboration().add(authorTp);
    return authorGp;
  }

  private AuthorTp createAuthorWithoutOrcid(String auid, String sequence) {
    var authorTp = new AuthorTp();
    authorTp.setAuid(auid);
    authorTp.setOrcid(null);
    authorTp.setSurname(randomString());
    authorTp.setGivenName(randomString());
    authorTp.setIndexedName(randomString());
    authorTp.setSeq(sequence);
    return authorTp;
  }

  private AuthorTp createAuthorWithNameAndId(String auid, String givenName, String surname) {
    var authorTp = new AuthorTp();
    authorTp.setAuid(auid);
    authorTp.setOrcid(null);
    authorTp.setSurname(surname);
    authorTp.setIndexedName(randomString());
    authorTp.setGivenName(givenName);
    authorTp.setSeq("1");
    return authorTp;
  }

  private AuthorTp createAuthorWithNameAndIdAndOrcId(
      String auid, String orcId, String givenName, String surname) {
    var authorTp = new AuthorTp();
    authorTp.setAuid(auid);
    authorTp.setOrcid(orcId);
    authorTp.setSurname(surname);
    authorTp.setIndexedName(randomString());
    authorTp.setGivenName(givenName);
    authorTp.setSeq("1");
    return authorTp;
  }

  private AuthorGroupTp createAuthorGroupWithCustomAuthor(AuthorTp authorTp, String country) {
    var affiliationTp = randomAffiliation(country);
    var organizationTp = new OrganizationTp();
    organizationTp.getContent().add(randomString());
    affiliationTp.getOrganization().add(organizationTp);

    var authorGp = new AuthorGroupTp();
    authorGp.setAffiliation(affiliationTp);
    authorGp.getAuthorOrCollaboration().add(authorTp);
    return authorGp;
  }

  private static AffiliationTp randomAffiliation(String country) {
    var affiliationTp = new AffiliationTp();
    affiliationTp.setAfid(randomNumericIdentifier());
    affiliationTp.setCountry(country);
    return affiliationTp;
  }

  private ContributorExtractor contributorExtractorFromDocument() {
    return new ContributorExtractor(
        new ScopusMappingService(scopusMappingRepository, Clock.systemUTC()), cristinConnection);
  }
}

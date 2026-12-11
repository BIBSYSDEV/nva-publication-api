package no.sikt.nva.scopus.conversion;

import static java.util.stream.Collectors.toSet;
import static java.util.stream.Collectors.toUnmodifiableMap;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import no.scopus.generated.AffiliationTp;
import no.scopus.generated.AuthorGroupTp;
import no.scopus.generated.AuthorTp;
import no.unit.nva.publication.scopusmapping.application.ScopusMappingService;
import no.unit.nva.publication.scopusmapping.domain.CristinOrganizationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAffiliationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAffiliationMapping;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorMapping;
import nva.commons.core.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The current mappings of the AUIDs and AFIDs in one Scopus record.
 *
 * @param cristinPersonsByScopusAuthor the Cristin person of each mapped AUID
 * @param cristinUnitsByScopusAffiliation the Cristin unit of each mapped AFID, which is the
 *     institution itself for a mapping at institution level
 */
public record ScopusRecordMappings(
    Map<String, CristinPersonIdentifier> cristinPersonsByScopusAuthor,
    Map<String, CristinOrganizationIdentifier> cristinUnitsByScopusAffiliation) {

  private static final Logger LOGGER = LoggerFactory.getLogger(ScopusRecordMappings.class);
  private static final String FOUND_MAPPINGS =
      "Found mappings for {} of {} Scopus authors and {} of {} Scopus affiliations";
  private static final String IGNORING_MALFORMED_IDENTIFIER =
      "Ignoring Scopus identifier {}, which is not a plain number and can't have a mapping";

  /**
   * Looks up every AUID and AFID in the author groups in one call. A blank or non-numeric
   * identifier has no mapping.
   */
  public static ScopusRecordMappings lookUp(
      ScopusMappingService scopusMappingService, List<AuthorGroupTp> authorGroups) {
    var scopusAuthorIdentifiers = scopusAuthorIdentifiersOf(authorGroups);
    var scopusAffiliationIdentifiers = scopusAffiliationIdentifiersOf(authorGroups);
    var mappings =
        scopusMappingService.findCurrentMappings(
            scopusAuthorIdentifiers, scopusAffiliationIdentifiers);
    LOGGER.info(
        FOUND_MAPPINGS,
        mappings.authorMappings().size(),
        scopusAuthorIdentifiers.size(),
        mappings.affiliationMappings().size(),
        scopusAffiliationIdentifiers.size());
    return new ScopusRecordMappings(
        mappings.authorMappings().values().stream()
            .collect(
                toUnmodifiableMap(
                    mapping -> mapping.scopusAuthorIdentifier().value(),
                    ScopusAuthorMapping::cristinPersonIdentifier)),
        mappings.affiliationMappings().values().stream()
            .collect(
                toUnmodifiableMap(
                    mapping -> mapping.scopusAffiliationIdentifier().value(),
                    ScopusAffiliationMapping::cristinUnitIdentifier)));
  }

  public Optional<CristinPersonIdentifier> cristinPerson(String scopusAuthorIdentifier) {
    return Optional.ofNullable(scopusAuthorIdentifier).map(cristinPersonsByScopusAuthor::get);
  }

  public Optional<CristinOrganizationIdentifier> cristinUnit(String scopusAffiliationIdentifier) {
    return Optional.ofNullable(scopusAffiliationIdentifier)
        .map(cristinUnitsByScopusAffiliation::get);
  }

  private static Set<ScopusAuthorIdentifier> scopusAuthorIdentifiersOf(
      List<AuthorGroupTp> authorGroups) {
    return authorGroups.stream()
        .map(AuthorGroupTp::getAuthorOrCollaboration)
        .flatMap(List::stream)
        .filter(AuthorTp.class::isInstance)
        .map(AuthorTp.class::cast)
        .map(AuthorTp::getAuid)
        .flatMap(auid -> parseOrIgnore(auid, ScopusAuthorIdentifier::new).stream())
        .collect(toSet());
  }

  private static Set<ScopusAffiliationIdentifier> scopusAffiliationIdentifiersOf(
      List<AuthorGroupTp> authorGroups) {
    return authorGroups.stream()
        .map(AuthorGroupTp::getAffiliation)
        .filter(Objects::nonNull)
        .map(AffiliationTp::getAfid)
        .flatMap(afid -> parseOrIgnore(afid, ScopusAffiliationIdentifier::new).stream())
        .collect(toSet());
  }

  private static <T> Optional<T> parseOrIgnore(String value, Function<String, T> identifierType) {
    if (StringUtils.isBlank(value)) {
      return Optional.empty();
    }
    try {
      return Optional.of(identifierType.apply(value));
    } catch (IllegalArgumentException exception) {
      LOGGER.warn(IGNORING_MALFORMED_IDENTIFIER, value);
      return Optional.empty();
    }
  }
}

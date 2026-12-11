package no.unit.nva.publication.create;

import static java.util.Objects.isNull;
import static java.util.stream.Collectors.groupingBy;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import no.unit.nva.importcandidate.ImportCandidate;
import no.unit.nva.importcandidate.ImportContributor;
import no.unit.nva.model.Contributor;
import no.unit.nva.model.Identity;
import no.unit.nva.model.additionalidentifiers.AdditionalIdentifier;
import no.unit.nva.publication.model.business.Resource;
import no.unit.nva.publication.scopusmapping.application.ScopusMappingService;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingConflictException;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappings;
import no.unit.nva.publication.scopusmapping.domain.ScopusPublicationContext;
import nva.commons.core.paths.UriWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Saves the Cristin person a curator chose for a Scopus author on import as the author's new
 * mapping, so that later imports use it.
 */
public class ScopusAuthorMappingUpdater {

  private static final Logger LOGGER = LoggerFactory.getLogger(ScopusAuthorMappingUpdater.class);
  private static final String SCOPUS_AUTHOR_IDENTIFIER = "scopus-auid";
  private static final String SAVED_MAPPING =
      "Saved Scopus author {} as Cristin person {} from Scopus publication {}";
  private static final String COULD_NOT_SAVE_MAPPING =
      "Could not save Scopus author {} as Cristin person {} from Scopus publication {}";
  private static final String COULD_NOT_SAVE_CORRECTIONS =
      "Could not save the Scopus author corrections of import candidate {}";
  private static final String MISSING_SCOPUS_IDENTIFIER =
      "Import candidate {} has no Scopus identifier, so its author corrections are not saved";
  private static final String UNUSABLE_CORRECTION =
      "Not saving the correction of Scopus author {} to {}: {}";
  private static final String MISSING_SEQUENCE_NUMBER = "the contributor has no sequence number";

  private final ScopusMappingService scopusMappingService;

  public ScopusAuthorMappingUpdater(ScopusMappingService scopusMappingService) {
    this.scopusMappingService = scopusMappingService;
  }

  /**
   * Saves a mapping for each Scopus author the curator gave another Cristin person. Logs failures
   * instead of throwing them, because the publication is already saved.
   */
  public void saveCorrections(
      Resource importedResource, ImportCandidate importCandidate, String curatorUsername) {
    try {
      var corrections = findCorrections(importedResource, importCandidate);
      if (corrections.isEmpty()) {
        return;
      }
      var scopusIdentifier = importCandidate.getScopusIdentifier();
      if (scopusIdentifier.isEmpty()) {
        LOGGER.warn(MISSING_SCOPUS_IDENTIFIER, importCandidate.getIdentifier());
        return;
      }
      saveAll(corrections, scopusIdentifier.get(), curatorUsername);
    } catch (RuntimeException exception) {
      LOGGER.error(COULD_NOT_SAVE_CORRECTIONS, importCandidate.getIdentifier(), exception);
    }
  }

  private static List<Correction> findCorrections(
      Resource importedResource, ImportCandidate importCandidate) {
    var candidateContributorsByScopusAuthor = candidateContributorsByScopusAuthor(importCandidate);
    return importedResource.getEntityDescription().getContributors().stream()
        .flatMap(
            contributor -> toCorrection(contributor, candidateContributorsByScopusAuthor).stream())
        .toList();
  }

  private static Map<String, List<ImportContributor>> candidateContributorsByScopusAuthor(
      ImportCandidate importCandidate) {
    return importCandidate.getEntityDescription().contributors().stream()
        .filter(contributor -> scopusAuthorIdentifier(contributor.identity()).isPresent())
        .collect(
            groupingBy(
                contributor -> scopusAuthorIdentifier(contributor.identity()).orElseThrow()));
  }

  /** A curator who removes the Cristin person of a Scopus author makes no correction. */
  private static Optional<Correction> toCorrection(
      Contributor contributor,
      Map<String, List<ImportContributor>> candidateContributorsByScopusAuthor) {
    var cristinId = contributor.identity().getId();
    var auid = scopusAuthorIdentifier(contributor.identity());
    if (isNull(cristinId) || auid.isEmpty()) {
      return Optional.empty();
    }
    var candidateContributors =
        candidateContributorsByScopusAuthor.getOrDefault(auid.get(), Collections.emptyList());
    return hasOtherCristinId(candidateContributors, cristinId)
        ? parseCorrection(auid.get(), cristinId, candidateContributors.getFirst().sequence())
        : Optional.empty();
  }

  /** True when the candidate had the Scopus author with another Cristin person or none. */
  private static boolean hasOtherCristinId(
      List<ImportContributor> candidateContributors, URI cristinIdAfterImport) {
    return candidateContributors.stream()
        .anyMatch(candidateContributor ->
            !Objects.equals(candidateContributor.identity().getId(), cristinIdAfterImport));
  }

  private static Optional<Correction> parseCorrection(
      String auid, URI cristinId, Integer sequenceNumber) {
    if (isNull(sequenceNumber)) {
      LOGGER.warn(UNUSABLE_CORRECTION, auid, cristinId, MISSING_SEQUENCE_NUMBER);
      return Optional.empty();
    }
    try {
      return Optional.of(
          new Correction(
              new ScopusAuthorIdentifier(auid),
              new CristinPersonIdentifier(UriWrapper.fromUri(cristinId).getLastPathElement()),
              sequenceNumber));
    } catch (IllegalArgumentException exception) {
      LOGGER.warn(UNUSABLE_CORRECTION, auid, cristinId, exception.getMessage());
      return Optional.empty();
    }
  }

  private void saveAll(
      List<Correction> corrections, String scopusIdentifier, String curatorUsername) {
    var currentMappings =
        scopusMappingService.findCurrentMappings(
            corrections.stream().map(Correction::scopusAuthor).toList(), Collections.emptyList());
    corrections.forEach(correction ->
        save(
            correction,
            currentRevision(currentMappings, correction),
            scopusIdentifier,
            curatorUsername));
  }

  private static Optional<Integer> currentRevision(
      ScopusMappings currentMappings, Correction correction) {
    return currentMappings
        .authorMapping(correction.scopusAuthor())
        .map(mapping -> mapping.version().revision());
  }

  /** Last writer wins: the expected revision is the one read just before the save. */
  private void save(
      Correction correction,
      Optional<Integer> currentRevision,
      String scopusIdentifier,
      String curatorUsername) {
    var scopusAuthor = correction.scopusAuthor().value();
    var cristinPerson = correction.cristinPerson().value();
    try {
      scopusMappingService.saveAuthorMapping(
          correction.scopusAuthor(),
          correction.cristinPerson(),
          new ScopusPublicationContext(scopusIdentifier, correction.sequenceNumber()),
          curatorUsername,
          currentRevision);
      LOGGER.info(SAVED_MAPPING, scopusAuthor, cristinPerson, scopusIdentifier);
    } catch (ScopusMappingConflictException | RuntimeException exception) {
      LOGGER.error(
          COULD_NOT_SAVE_MAPPING, scopusAuthor, cristinPerson, scopusIdentifier, exception);
    }
  }

  private static Optional<String> scopusAuthorIdentifier(Identity identity) {
    return Optional.ofNullable(identity.getAdditionalIdentifiers()).stream()
        .flatMap(List::stream)
        .filter(identifier -> SCOPUS_AUTHOR_IDENTIFIER.equalsIgnoreCase(identifier.sourceName()))
        .map(AdditionalIdentifier::value)
        .filter(Objects::nonNull)
        .findFirst();
  }

  private record Correction(
      ScopusAuthorIdentifier scopusAuthor,
      CristinPersonIdentifier cristinPerson,
      int sequenceNumber) {}
}

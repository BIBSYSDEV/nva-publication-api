package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

import java.time.Instant;

/**
 * The mapping of a Scopus author to a Cristin person.
 *
 * @param scopusAuthorIdentifier the Scopus author that is mapped
 * @param cristinPersonIdentifier the Cristin person the author is mapped to. A deleted mapping
 *     keeps its last person.
 * @param scopusName the latest name seen in Scopus for the author, or null
 * @param orcid the author's ORCID as seen in Scopus, such as {@code 0000-0002-1825-0097}, or null
 * @param needsReview true when a curator should check the mapping. The PIA migration sets it when
 *     PIA had more than one candidate person, and every save by a curator clears it.
 * @param piaMappingCounts how well founded the mapping was in PIA, or null unless the PIA migration
 *     wrote the version
 * @param version who wrote this version of the mapping, and when
 */
public record ScopusAuthorMapping(
    ScopusAuthorIdentifier scopusAuthorIdentifier,
    CristinPersonIdentifier cristinPersonIdentifier,
    String scopusName,
    String orcid,
    boolean needsReview,
    PiaMappingCounts piaMappingCounts,
    ScopusMappingVersion version)
    implements ScopusMapping {

  public ScopusAuthorMapping {
    requireNonNull(scopusAuthorIdentifier, "scopusAuthorIdentifier");
    requireNonNull(cristinPersonIdentifier, "cristinPersonIdentifier");
    requireNonNull(version, "version");
  }

  /** The first mapping of a Scopus author that had none, as a curator creates it. */
  public static ScopusAuthorMapping createdByCurator(
      ScopusAuthorIdentifier scopusAuthorIdentifier,
      CristinPersonIdentifier cristinPersonIdentifier,
      String username,
      Instant createdAt) {
    return new ScopusAuthorMapping(
        scopusAuthorIdentifier,
        cristinPersonIdentifier,
        null,
        null,
        false,
        null,
        ScopusMappingVersion.firstByCurator(username, createdAt));
  }

  /**
   * The next version of this mapping, as a curator saves it with the given person. It is the
   * curator's own: not flagged for review, and without the counts from PIA. It keeps what describes
   * the Scopus author. Saving the person the author is already mapped to is a confirmation, and
   * gives a new version like any other save. Saving over a deleted mapping brings it back.
   */
  public ScopusAuthorMapping nextVersion(
      CristinPersonIdentifier newCristinPersonIdentifier, String username, Instant savedAt) {
    return new ScopusAuthorMapping(
        scopusAuthorIdentifier,
        newCristinPersonIdentifier,
        scopusName,
        orcid,
        false,
        null,
        version.nextByCurator(username, savedAt));
  }
}

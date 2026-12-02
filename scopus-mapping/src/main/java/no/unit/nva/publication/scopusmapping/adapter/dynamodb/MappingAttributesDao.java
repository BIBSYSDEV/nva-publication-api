package no.unit.nva.publication.scopusmapping.adapter.dynamodb;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT;
import static java.util.Objects.isNull;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Optional;
import no.unit.nva.publication.scopusmapping.domain.PiaMappingCounts;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingSource;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingVersion;

/**
 * The stored attributes that author and affiliation mapping items have in common. Absent values are
 * left out of the item. The module README describes the stored format.
 *
 * @param scopusName the latest name seen in Scopus, or null
 * @param mappingCount the PIA rows that pointed to the chosen Cristin identifier. Only on the
 *     migrated version.
 * @param totalMappingCount all PIA rows for the Scopus identifier. Only on the migrated version.
 * @param needsReview true when a curator should check the mapping. Only stored when true, and false
 *     when absent.
 * @param source {@code PIA_MIGRATION} or {@code CURATOR}
 * @param updatedAt when the version was written, as an ISO-8601 UTC instant with milliseconds, such
 *     as {@code 2026-11-02T08:00:00.000Z}
 * @param updatedBy the curator's username, or {@code pia-migration} for the migration
 * @param revision 1 for the first version, and one more for each write. Stored as a whole number,
 *     since writes are conditioned on it.
 * @param deleted true when the version is a deletion. Only stored when true, and false when absent.
 */
record MappingAttributesDao(
    String scopusName,
    Integer mappingCount,
    Integer totalMappingCount,
    @JsonInclude(NON_DEFAULT) boolean needsReview,
    ScopusMappingSource source,
    String updatedAt,
    String updatedBy,
    Integer revision,
    @JsonInclude(NON_DEFAULT) boolean deleted) {

  static MappingAttributesDao of(
      String scopusName,
      boolean needsReview,
      PiaMappingCounts piaMappingCounts,
      ScopusMappingVersion version) {
    var counts = Optional.ofNullable(piaMappingCounts);
    return new MappingAttributesDao(
        scopusName,
        counts.map(PiaMappingCounts::mappingCount).orElse(null),
        counts.map(PiaMappingCounts::totalMappingCount).orElse(null),
        needsReview,
        version.source(),
        ScopusMappingKeys.timestamp(version.updatedAt()),
        version.updatedBy(),
        version.revision(),
        version.deleted());
  }

  PiaMappingCounts toPiaMappingCounts() {
    return isNull(mappingCount) && isNull(totalMappingCount)
        ? null
        : new PiaMappingCounts(mappingCount, totalMappingCount);
  }

  /** A missing {@code updatedAt} is passed on as null, so the version rejects it by name. */
  ScopusMappingVersion toVersion() {
    var updatedAtInstant = isNull(updatedAt) ? null : Instant.parse(updatedAt);
    return new ScopusMappingVersion(source, updatedAtInstant, updatedBy, revision, deleted);
  }
}

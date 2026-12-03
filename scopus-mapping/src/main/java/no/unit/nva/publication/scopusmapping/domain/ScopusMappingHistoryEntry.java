package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

import java.util.List;

/**
 * One written version of a mapping, as kept in its history.
 *
 * @param mapping the mapping as this version wrote it
 * @param publicationContext the publication a curator saved the version from, or null on the
 *     migrated version and on deletions
 * @param candidates every candidate PIA had for the Scopus identifier on the version the PIA
 *     migration wrote, and empty on every other version
 * @param <T> the kind of mapping, author or affiliation
 */
public record ScopusMappingHistoryEntry<T extends ScopusMapping>(
    T mapping, ScopusPublicationContext publicationContext, List<PiaCandidate> candidates) {

  public ScopusMappingHistoryEntry {
    requireNonNull(mapping, "mapping");
    candidates = List.copyOf(candidates);
  }
}

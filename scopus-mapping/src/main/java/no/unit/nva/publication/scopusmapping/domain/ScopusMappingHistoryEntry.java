package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

import java.util.List;

/**
 * One written version of a mapping, as kept in its history. {@code publicationContext} is null
 * unless a curator saved the version. {@code candidates} lists every candidate PIA had for the
 * Scopus identifier, on the version the PIA migration wrote, and is empty otherwise.
 */
public record ScopusMappingHistoryEntry<T extends ScopusMapping>(
    T mapping, ScopusPublicationContext publicationContext, List<PiaCandidate> candidates) {

  public ScopusMappingHistoryEntry {
    requireNonNull(mapping, "mapping");
    candidates = List.copyOf(candidates);
  }
}

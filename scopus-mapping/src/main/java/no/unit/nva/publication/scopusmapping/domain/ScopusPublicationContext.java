package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

/**
 * Where a curator saved an author mapping from: the Scopus publication, and the author's sequence
 * number in it.
 */
public record ScopusPublicationContext(String scopusPublicationIdentifier, int sequenceNumber) {

  public ScopusPublicationContext {
    requireNonNull(scopusPublicationIdentifier, "scopusPublicationIdentifier");
  }
}

package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

/**
 * Where a curator saved an author mapping from.
 *
 * @param scopusPublicationIdentifier the Scopus publication, such as {@code 2-s2.0-85200000001}
 * @param sequenceNumber the author's sequence number in that publication
 */
public record ScopusPublicationContext(String scopusPublicationIdentifier, int sequenceNumber) {

  public ScopusPublicationContext {
    requireNonNull(scopusPublicationIdentifier, "scopusPublicationIdentifier");
  }
}

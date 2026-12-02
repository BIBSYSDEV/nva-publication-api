package no.unit.nva.publication.scopusmapping.adapter.dynamodb;

import static java.util.Collections.emptyList;
import static java.util.Objects.isNull;

import java.util.List;
import java.util.Map;
import no.unit.nva.publication.scopusmapping.domain.PiaCandidate;
import no.unit.nva.publication.scopusmapping.domain.ScopusPublicationContext;

/**
 * The stored attributes that only {@code HISTORY} items have.
 *
 * @param scopusPublicationIdentifier the Scopus publication a curator saved the version from.
 *     Stored together with {@code sequenceNumber}, and absent on the migrated version and on
 *     deletions.
 * @param sequenceNumber the author's sequence number in that publication
 * @param candidates every candidate PIA had, only on the migrated version. Stored as a list of maps
 *     whose values are strings, numbers or booleans, and read as text.
 */
record HistoryAttributesDao(
    String scopusPublicationIdentifier,
    Integer sequenceNumber,
    List<Map<String, String>> candidates) {

  static HistoryAttributesDao of(ScopusPublicationContext publicationContext) {
    return new HistoryAttributesDao(
        publicationContext.scopusPublicationIdentifier(),
        publicationContext.sequenceNumber(),
        null);
  }

  /**
   * A curator's save stores both attributes, and the PIA migration neither, so one without the
   * other is a malformed item.
   */
  ScopusPublicationContext toPublicationContext() {
    if (isNull(scopusPublicationIdentifier) && isNull(sequenceNumber)) {
      return null;
    }
    if (isNull(scopusPublicationIdentifier) || isNull(sequenceNumber)) {
      throw new IllegalArgumentException(
          ("scopusPublicationIdentifier (%s) and sequenceNumber (%s) "
                  + "must both be stored or both be absent")
              .formatted(scopusPublicationIdentifier, sequenceNumber));
    }
    return new ScopusPublicationContext(scopusPublicationIdentifier, sequenceNumber);
  }

  List<PiaCandidate> toPiaCandidates() {
    return isNull(candidates) ? emptyList() : candidates.stream().map(PiaCandidate::new).toList();
  }
}

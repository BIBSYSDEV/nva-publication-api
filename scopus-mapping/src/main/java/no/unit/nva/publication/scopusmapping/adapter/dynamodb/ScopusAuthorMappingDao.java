package no.unit.nva.publication.scopusmapping.adapter.dynamodb;

import static no.unit.nva.publication.scopusmapping.adapter.dynamodb.ScopusMappingKeys.CURRENT_SORT_KEY;
import static no.unit.nva.publication.scopusmapping.adapter.dynamodb.ScopusMappingKeys.authorIdentifierOf;
import static no.unit.nva.publication.scopusmapping.adapter.dynamodb.ScopusMappingKeys.authorPartitionKey;
import static no.unit.nva.publication.scopusmapping.adapter.dynamodb.ScopusMappingKeys.historySortKey;
import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_PARTITION_KEY_NAME;
import static no.unit.nva.publication.storage.model.DatabaseConstants.PRIMARY_KEY_SORT_KEY_NAME;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.Map;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorMapping;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingHistoryEntry;
import no.unit.nva.publication.scopusmapping.domain.ScopusPublicationContext;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * A stored author mapping item. The PIA migration script writes the same items, so any change here
 * must be made there too (see the golden file described in the module README). The identifier
 * attributes leave Cristin out of their names on purpose, as the README explains.
 *
 * @param partitionKey {@code AUTHOR#SCOPUS#} followed by the Scopus author identifier
 * @param sortKey {@code CURRENT}, or {@code HISTORY#{updatedAt}#{revision}} for a version in the
 *     history
 * @param type always {@code ScopusAuthorMapping}
 * @param personIdentifier the person, as a Cristin person identifier such as {@code 12345}
 * @param orcid the author's ORCID as seen in Scopus, such as {@code 0000-0002-1825-0097}, or null
 * @param attributes the attributes author and affiliation items have in common, stored flat
 * @param history the attributes only {@code HISTORY} items have, stored flat
 */
record ScopusAuthorMappingDao(
    @JsonProperty(PRIMARY_KEY_PARTITION_KEY_NAME) String partitionKey,
    @JsonProperty(PRIMARY_KEY_SORT_KEY_NAME) String sortKey,
    String type,
    String personIdentifier,
    String orcid,
    @JsonUnwrapped MappingAttributesDao attributes,
    @JsonUnwrapped HistoryAttributesDao history) {

  static final String TYPE = "ScopusAuthorMapping";

  static ScopusAuthorMappingDao current(ScopusAuthorMapping mapping) {
    return of(mapping, CURRENT_SORT_KEY, null);
  }

  /** The immutable copy of a version that a curator saved. */
  static ScopusAuthorMappingDao history(
      ScopusAuthorMapping mapping, ScopusPublicationContext publicationContext) {
    return of(
        mapping, historySortKey(mapping.version()), HistoryAttributesDao.of(publicationContext));
  }

  static ScopusAuthorMappingDao fromItem(Map<String, AttributeValue> item) {
    return ScopusMappingItems.fromItem(item, ScopusAuthorMappingDao.class);
  }

  Map<String, AttributeValue> toItem() {
    return ScopusMappingItems.toItem(this);
  }

  /** Builds the mapping, which checks every identifier and invariant of the stored item. */
  ScopusAuthorMapping toMapping() {
    if (!TYPE.equals(type)) {
      throw new IllegalArgumentException(
          "Scopus mapping item %s has type %s, not %s".formatted(partitionKey, type, TYPE));
    }
    return new ScopusAuthorMapping(
        authorIdentifierOf(partitionKey),
        new CristinPersonIdentifier(personIdentifier),
        attributes.scopusName(),
        orcid,
        attributes.needsReview(),
        attributes.toPiaMappingCounts(),
        attributes.toVersion());
  }

  ScopusMappingHistoryEntry<ScopusAuthorMapping> toHistoryEntry() {
    return new ScopusMappingHistoryEntry<>(
        toMapping(), history.toPublicationContext(), history.toPiaCandidates());
  }

  private static ScopusAuthorMappingDao of(
      ScopusAuthorMapping mapping, String sortKey, HistoryAttributesDao history) {
    return new ScopusAuthorMappingDao(
        authorPartitionKey(mapping.scopusAuthorIdentifier()),
        sortKey,
        TYPE,
        mapping.cristinPersonIdentifier().value(),
        mapping.orcid(),
        MappingAttributesDao.of(
            mapping.scopusName(),
            mapping.needsReview(),
            mapping.piaMappingCounts(),
            mapping.version()),
        history);
  }
}

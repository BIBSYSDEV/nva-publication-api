package no.sikt.nva.scopus.utils;

import static java.util.Objects.nonNull;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import no.unit.nva.publication.scopusmapping.domain.CristinOrganizationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.CristinPersonIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAffiliationIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAffiliationMapping;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorIdentifier;
import no.unit.nva.publication.scopusmapping.domain.ScopusAuthorMapping;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingHistoryEntry;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingRepository;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingSource;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappingVersion;
import no.unit.nva.publication.scopusmapping.domain.ScopusMappings;
import no.unit.nva.publication.scopusmapping.domain.ScopusPublicationContext;

/** Keeps mappings in memory and records every lookup, for the Scopus import tests. */
public class FakeScopusMappingRepository implements ScopusMappingRepository {

  private static final ScopusMappingVersion MIGRATED_VERSION =
      new ScopusMappingVersion(
          ScopusMappingSource.PIA_MIGRATION,
          Instant.parse("2026-11-02T08:00:00.000Z"),
          "pia-migration",
          1,
          false);

  private final Map<ScopusAuthorIdentifier, ScopusAuthorMapping> authorMappings =
      new ConcurrentHashMap<>();
  private final Map<ScopusAffiliationIdentifier, ScopusAffiliationMapping> affiliationMappings =
      new ConcurrentHashMap<>();
  private final List<Lookup> lookups = new ArrayList<>();
  private RuntimeException failure;

  public void addAuthorMapping(String scopusAuthorIdentifier, String cristinPersonIdentifier) {
    var author = new ScopusAuthorIdentifier(scopusAuthorIdentifier);
    authorMappings.put(
        author,
        new ScopusAuthorMapping(
            author,
            new CristinPersonIdentifier(cristinPersonIdentifier),
            null,
            null,
            false,
            null,
            MIGRATED_VERSION));
  }

  public void addAffiliationMapping(
      String scopusAffiliationIdentifier, String cristinUnitIdentifier) {
    var affiliation = new ScopusAffiliationIdentifier(scopusAffiliationIdentifier);
    var unit = new CristinOrganizationIdentifier(cristinUnitIdentifier);
    affiliationMappings.put(
        affiliation,
        new ScopusAffiliationMapping(
            affiliation, unit.topLevel(), unit, null, false, null, MIGRATED_VERSION));
  }

  public void failEveryLookupWith(RuntimeException failure) {
    this.failure = failure;
  }

  public synchronized List<Lookup> lookups() {
    return List.copyOf(lookups);
  }

  @Override
  public synchronized ScopusMappings findCurrentMappings(
      Collection<ScopusAuthorIdentifier> scopusAuthorIdentifiers,
      Collection<ScopusAffiliationIdentifier> scopusAffiliationIdentifiers) {
    lookups.add(
        new Lookup(
            List.copyOf(scopusAuthorIdentifiers), List.copyOf(scopusAffiliationIdentifiers)));
    if (nonNull(failure)) {
      throw failure;
    }
    return new ScopusMappings(
        scopusAuthorIdentifiers.stream()
            .distinct()
            .filter(authorMappings::containsKey)
            .collect(toUnmodifiableMap(identity(), authorMappings::get)),
        scopusAffiliationIdentifiers.stream()
            .distinct()
            .filter(affiliationMappings::containsKey)
            .collect(toUnmodifiableMap(identity(), affiliationMappings::get)));
  }

  @Override
  public Optional<ScopusAuthorMapping> findAuthorMapping(
      ScopusAuthorIdentifier scopusAuthorIdentifier) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void saveAuthorMapping(
      ScopusAuthorMapping newVersion, ScopusPublicationContext publicationContext) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<ScopusMappingHistoryEntry<ScopusAuthorMapping>> findAuthorMappingHistory(
      ScopusAuthorIdentifier scopusAuthorIdentifier) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<ScopusMappingHistoryEntry<ScopusAffiliationMapping>> findAffiliationMappingHistory(
      ScopusAffiliationIdentifier scopusAffiliationIdentifier) {
    throw new UnsupportedOperationException();
  }

  /** The identifiers of one call to {@link #findCurrentMappings}. */
  public record Lookup(
      List<ScopusAuthorIdentifier> scopusAuthorIdentifiers,
      List<ScopusAffiliationIdentifier> scopusAffiliationIdentifiers) {}
}

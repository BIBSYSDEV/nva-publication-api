package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

/**
 * The mapping of a Scopus affiliation to a Cristin institution and a unit of that institution.
 *
 * @param scopusAffiliationIdentifier the Scopus affiliation that is mapped
 * @param cristinInstitutionIdentifier the institution, as a top-level organization such as {@code
 *     194.0.0.0}
 * @param cristinUnitIdentifier the unit of the institution, such as {@code 194.63.10.0}. Always
 *     set: a mapping at institution level has the institution itself as its unit.
 * @param scopusName the latest name seen in Scopus for the affiliation, or null
 * @param needsReview true when a curator should check the mapping. The PIA migration sets it when
 *     PIA had candidates in more than one institution.
 * @param piaMappingCounts how well founded the mapping was in PIA, or null unless the PIA migration
 *     wrote the version
 * @param version who wrote this version of the mapping, and when
 */
public record ScopusAffiliationMapping(
    ScopusAffiliationIdentifier scopusAffiliationIdentifier,
    CristinOrganizationIdentifier cristinInstitutionIdentifier,
    CristinOrganizationIdentifier cristinUnitIdentifier,
    String scopusName,
    boolean needsReview,
    PiaMappingCounts piaMappingCounts,
    ScopusMappingVersion version)
    implements ScopusMapping {

  public ScopusAffiliationMapping {
    requireNonNull(scopusAffiliationIdentifier, "scopusAffiliationIdentifier");
    requireNonNull(cristinInstitutionIdentifier, "cristinInstitutionIdentifier");
    requireNonNull(cristinUnitIdentifier, "cristinUnitIdentifier");
    requireNonNull(version, "version");
    if (!cristinInstitutionIdentifier.isTopLevel()) {
      throw new IllegalArgumentException(
          "Cristin institution %s of Scopus affiliation %s is not a top-level organization"
              .formatted(
                  cristinInstitutionIdentifier.value(), scopusAffiliationIdentifier.value()));
    }
    if (!cristinUnitIdentifier.topLevel().equals(cristinInstitutionIdentifier)) {
      throw new IllegalArgumentException(
          "Cristin unit %s of Scopus affiliation %s is not a unit of institution %s"
              .formatted(
                  cristinUnitIdentifier.value(),
                  scopusAffiliationIdentifier.value(),
                  cristinInstitutionIdentifier.value()));
    }
  }
}

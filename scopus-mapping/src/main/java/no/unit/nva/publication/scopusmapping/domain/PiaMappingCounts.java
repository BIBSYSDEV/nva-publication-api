package no.unit.nva.publication.scopusmapping.domain;

/**
 * How well founded a migrated mapping was in PIA, where "5 of 7" is a contested mapping. Only the
 * version written by the PIA migration has counts.
 *
 * @param mappingCount the PIA rows for the Scopus identifier that pointed to the chosen Cristin
 *     identifier
 * @param totalMappingCount all PIA rows for the Scopus identifier
 */
public record PiaMappingCounts(Integer mappingCount, Integer totalMappingCount) {}

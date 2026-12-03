package no.unit.nva.publication.scopusmapping.domain;

/** Who wrote a version of a mapping. */
public enum ScopusMappingSource {
  /** The script that migrated the mappings from PIA. */
  PIA_MIGRATION,
  /** A curator in NVA. */
  CURATOR
}

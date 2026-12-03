package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

import java.util.Map;

/**
 * One candidate PIA had for a Scopus identifier, kept on the version the PIA migration wrote.
 *
 * @param attributes the candidate's Cristin identifiers, in the same names and formats as on the
 *     mapping, with {@code publicationCount} and, for authors, {@code lastChanged}. Every value is
 *     text, and none is null.
 */
public record PiaCandidate(Map<String, String> attributes) {

  public PiaCandidate {
    requireNonNull(attributes, "attributes");
    attributes.forEach(
        (name, value) -> requireNonNull(value, "PIA candidate attribute %s".formatted(name)));
    attributes = Map.copyOf(attributes);
  }
}

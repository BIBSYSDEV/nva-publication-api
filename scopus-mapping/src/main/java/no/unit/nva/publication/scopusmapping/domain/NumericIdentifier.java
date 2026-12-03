package no.unit.nva.publication.scopusmapping.domain;

import static java.util.Objects.requireNonNull;

import java.util.regex.Pattern;

/**
 * An identifier that is a plain number, such as {@code 12345}. Never a URI, and never with leading
 * zeros, since {@code 012345} would be a second key for the same identifier.
 */
public interface NumericIdentifier {

  Pattern NUMBER_WITHOUT_LEADING_ZEROS = Pattern.compile("[1-9]\\d*");

  String value();

  static String requireNumeric(String value, String name) {
    requireNonNull(value, name);
    if (!NUMBER_WITHOUT_LEADING_ZEROS.matcher(value).matches()) {
      throw new IllegalArgumentException(
          "%s must be a plain number without leading zeros: %s".formatted(name, value));
    }
    return value;
  }
}

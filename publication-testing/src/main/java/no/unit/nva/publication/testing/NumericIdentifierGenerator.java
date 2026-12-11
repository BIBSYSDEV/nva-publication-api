package no.unit.nva.publication.testing;

import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;

public final class NumericIdentifierGenerator {

  private NumericIdentifierGenerator() {}

  /** A random AUID, AFID or Cristin person number: digits without leading zeros. */
  public static String randomNumericIdentifier() {
    return String.valueOf(randomInteger(Integer.MAX_VALUE - 1) + 1);
  }
}

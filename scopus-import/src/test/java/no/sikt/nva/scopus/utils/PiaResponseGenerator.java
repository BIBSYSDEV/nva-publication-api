package no.sikt.nva.scopus.utils;

import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;
import static nva.commons.core.attempt.Try.attempt;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import no.sikt.nva.scopus.conversion.model.pia.Affiliation;
import no.sikt.nva.scopus.conversion.model.pia.Affiliation.Builder;
import no.unit.nva.commons.json.JsonUtils;

public class PiaResponseGenerator {

  private PiaResponseGenerator() {}

  public static String convertAffiliationsToJson(List<Affiliation> affiliations) {
    return attempt(() -> JsonUtils.dtoObjectMapper.writeValueAsString(affiliations)).orElseThrow();
  }

  public static List<Affiliation> generateAffiliations(String cristinId) {
    var affiliationsWithoutNullValues =
        IntStream.range(0, randomInteger(20) + 1)
            .boxed()
            .map(i -> generateAffiliation(cristinId, generateUniqueRandomIntegers()))
            .collect(Collectors.toList());
    var affiliationsWithoutUnit =
        IntStream.range(0, randomInteger(20) + 1)
            .boxed()
            .map(i -> generateAffiliationWithoutUnit(cristinId, generateUniqueRandomIntegers()))
            .collect(Collectors.toList());
    var affiliationsWithoutCount =
        IntStream.range(0, randomInteger(20) + 1)
            .boxed()
            .map(i -> generateAffiliationWithoutCount(cristinId))
            .collect(Collectors.toList());
    var affiliationsWithoutId =
        IntStream.range(0, randomInteger(20) + 1)
            .boxed()
            .map(i -> generateAffiliationWithoutId(cristinId, generateUniqueRandomIntegers()))
            .collect(Collectors.toList());
    return Stream.of(
            affiliationsWithoutNullValues,
            affiliationsWithoutCount,
            affiliationsWithoutUnit,
            affiliationsWithoutId)
        .flatMap(Collection::stream)
        .collect(Collectors.toList());
  }

  public static Affiliation generateAffiliation(
      String cristinId, Iterator<Integer> uniqueRandomIntegers) {
    return new Builder()
        .withInstitution(cristinId)
        .withUnit(createUnitId(cristinId))
        .withCount(String.valueOf(uniqueRandomIntegers.next()))
        .build();
  }

  public static Affiliation generateAffiliationWithoutCount(String cristinId) {
    return new Builder()
        .withInstitution(cristinId)
        .withUnit(createUnitId(cristinId))
        .withCount(null)
        .build();
  }

  public static Affiliation generateAffiliationWithoutId(
      String cristinId, Iterator<Integer> uniqueRandomIntegers) {
    return new Builder()
        .withInstitution(null)
        .withUnit(createUnitId(cristinId))
        .withCount(String.valueOf(uniqueRandomIntegers.next()))
        .build();
  }

  public static Affiliation generateAffiliationWithoutUnit(
      String cristinId, Iterator<Integer> uniqueRandomIntegers) {
    return new Builder()
        .withInstitution(cristinId)
        .withUnit(null)
        .withCount(String.valueOf(uniqueRandomIntegers.next()))
        .build();
  }

  private static Iterator<Integer> generateUniqueRandomIntegers() {
    return new Random()
        .ints(0, 1000)
        .distinct() // Ensure uniqueness
        .limit(100) // Limit to 'limit' integers
        .boxed() // Convert to Integer objects
        .toList()
        .iterator();
  }

  private static String createUnitId(String cristinId) {
    return cristinId + "." + randomInteger() + "." + randomInteger();
  }
}

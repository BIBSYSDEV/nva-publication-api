package no.unit.nva.model;

import static no.unit.nva.commons.json.JsonUtils.dtoObjectMapper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import java.net.URI;
import no.unit.nva.model.additionalidentifiers.AdditionalIdentifierBase;
import no.unit.nva.model.additionalidentifiers.DoiIdentifier;
import no.unit.nva.model.additionalidentifiers.SourceName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DoiIdentifierTest {

  private static final String NORMALIZED_DOI = "https://doi.org/10.21378/fnkr-6b25";
  private static final String DOI_IDENTIFIER_JSON_TEMPLATE =
      """
      {
        "type": "DoiIdentifier",
        "sourceName": "nva@sikt",
        "value": "%s"
      }\
      """;

  @ParameterizedTest
  @ValueSource(
      strings = {
        NORMALIZED_DOI,
        "https://DOI.ORG/10.21378/fnkr-6b25",
        "http://doi.org/10.21378/fnkr-6b25",
        "https://dx.doi.org/10.21378/fnkr-6b25"
      })
  void shouldSerializeDoiIdentifierWithNormalizedDoi(String doi) throws JsonProcessingException {
    var json = DOI_IDENTIFIER_JSON_TEMPLATE.formatted(doi);

    var identifier =
        assertInstanceOf(
            DoiIdentifier.class, dtoObjectMapper.readValue(json, AdditionalIdentifierBase.class));

    assertEquals(URI.create(NORMALIZED_DOI), identifier.uri());
    assertEquals(
        dtoObjectMapper.readTree(DOI_IDENTIFIER_JSON_TEMPLATE.formatted(NORMALIZED_DOI)),
        dtoObjectMapper.readTree(dtoObjectMapper.writeValueAsString(identifier)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "10.21378/fnkr-6b25",
        "https://example.com/10.21378/fnkr-6b25",
        "ftp://doi.org/10.21378/fnkr-6b25",
        "https://doi.org/"
      })
  void shouldRejectValueThatIsNotDoiUri(String invalidDoi) {
    var json = DOI_IDENTIFIER_JSON_TEMPLATE.formatted(invalidDoi);
    var source = SourceName.nva();
    var uri = URI.create(invalidDoi);

    assertThrows(
        ValueInstantiationException.class,
        () -> dtoObjectMapper.readValue(json, AdditionalIdentifierBase.class));
    assertThrows(IllegalArgumentException.class, () -> new DoiIdentifier(source, uri));
  }
}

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
import org.junit.jupiter.api.Test;

class DoiIdentifierTest {

  private static final String DOI = "https://doi.org/10.21378/fnkr-6b25";
  private static final String DOI_WITHOUT_HOST = "10.21378/fnkr-6b25";
  private static final String DOI_IDENTIFIER_JSON_TEMPLATE =
      """
      {
        "type": "DoiIdentifier",
        "sourceName": "nva@sikt",
        "value": "%s"
      }\
      """;

  @Test
  void shouldRoundTripDoiIdentifierThroughJson() throws JsonProcessingException {
    var json = DOI_IDENTIFIER_JSON_TEMPLATE.formatted(DOI);

    var identifier =
        assertInstanceOf(
            DoiIdentifier.class, dtoObjectMapper.readValue(json, AdditionalIdentifierBase.class));

    assertEquals(URI.create(DOI), identifier.uri());
    assertEquals(
        dtoObjectMapper.readTree(json),
        dtoObjectMapper.readTree(dtoObjectMapper.writeValueAsString(identifier)));
  }

  @Test
  void shouldRejectDoiThatIsNotResolvableByDoiOrg() {
    var json = DOI_IDENTIFIER_JSON_TEMPLATE.formatted(DOI_WITHOUT_HOST);

    assertThrows(
        ValueInstantiationException.class,
        () -> dtoObjectMapper.readValue(json, AdditionalIdentifierBase.class));
  }
}

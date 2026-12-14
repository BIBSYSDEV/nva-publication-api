package no.unit.nva.model;

import static no.unit.nva.commons.json.JsonUtils.dtoObjectMapper;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonProcessingException;
import no.unit.nva.model.additionalidentifiers.AdditionalIdentifierBase;
import org.junit.jupiter.api.Test;

class DoiIdentifierTest {

  private static final String DOI_IDENTIFIER_JSON =
      """
      {
        "type": "DoiIdentifier",
        "sourceName": "nva@sikt",
        "value": "https://doi.org/10.21378/fnkr-6b25"
      }\
      """;

  @Test
  void shouldRoundTripDoiIdentifierThroughJson() throws JsonProcessingException {
    var identifier = dtoObjectMapper.readValue(DOI_IDENTIFIER_JSON, AdditionalIdentifierBase.class);

    assertEquals("DoiIdentifier", identifier.getClass().getSimpleName());
    assertEquals(
        dtoObjectMapper.readTree(DOI_IDENTIFIER_JSON),
        dtoObjectMapper.readTree(dtoObjectMapper.writeValueAsString(identifier)));
  }
}

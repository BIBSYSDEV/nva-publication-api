package no.unit.nva.publication.scopusmapping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PiaCandidateTest {

  private static final String PERSON_IDENTIFIER = "personIdentifier";

  @Test
  void shouldKeepItsOwnCopyOfTheAttributes() {
    var attributes = new HashMap<String, String>();
    attributes.put(PERSON_IDENTIFIER, "1001");
    var candidate = new PiaCandidate(attributes);

    attributes.put(PERSON_IDENTIFIER, "1002");

    assertThat(candidate.attributes()).containsExactlyEntriesOf(Map.of(PERSON_IDENTIFIER, "1001"));
  }

  @Test
  void shouldNotLetTheAttributesBeChanged() {
    var candidate = new PiaCandidate(Map.of(PERSON_IDENTIFIER, "1001"));

    assertThatThrownBy(() -> candidate.attributes().put(PERSON_IDENTIFIER, "1002"))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void shouldRejectNullValueNamingTheAttribute() {
    var attributes = new HashMap<String, String>();
    attributes.put(PERSON_IDENTIFIER, null);

    assertThatNullPointerException()
        .isThrownBy(() -> new PiaCandidate(attributes))
        .withMessage("PIA candidate attribute " + PERSON_IDENTIFIER);
  }

  @Test
  void shouldRejectNullAttributes() {
    assertThatNullPointerException()
        .isThrownBy(() -> new PiaCandidate(null))
        .withMessage("attributes");
  }
}

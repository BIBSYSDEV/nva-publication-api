package no.unit.nva.model.additionalidentifiers;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;

public record DoiIdentifier(@JsonIgnore SourceName source, @JsonIgnore URI uri)
    implements AdditionalIdentifierBase {

  static final String TYPE = "DoiIdentifier";

  @JsonCreator
  private DoiIdentifier(
      @JsonProperty("sourceName") String sourceName, @JsonProperty("value") String value) {
    this(new SourceName(sourceName), URI.create(value));
  }

  @Override
  public String sourceName() {
    return source.toString();
  }

  @Override
  public String value() {
    return uri.toString();
  }
}

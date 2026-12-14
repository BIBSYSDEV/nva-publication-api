package no.unit.nva.model.additionalidentifiers;

import static java.util.Objects.isNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;

public record DoiIdentifier(@JsonIgnore SourceName source, @JsonIgnore URI uri)
    implements AdditionalIdentifierBase {

  static final String TYPE = "DoiIdentifier";
  private static final String DOI_HOST = "doi.org";
  private static final String INVALID_DOI_MESSAGE = "DOI must be a URI with host doi.org: %s";

  public DoiIdentifier {
    if (isNull(uri) || !DOI_HOST.equalsIgnoreCase(uri.getHost())) {
      throw new IllegalArgumentException(INVALID_DOI_MESSAGE.formatted(uri));
    }
  }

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

package no.unit.nva.model.additionalidentifiers;

import static java.util.Objects.isNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import nva.commons.core.paths.UriWrapper;
import nva.commons.doi.DoiConverter;
import nva.commons.doi.DoiValidator;

public record DoiIdentifier(@JsonIgnore SourceName source, @JsonIgnore URI uri)
    implements AdditionalIdentifierBase {

  static final String TYPE = "DoiIdentifier";
  private static final String INVALID_DOI_MESSAGE = "DOI must be a doi.org URI: %s";

  public DoiIdentifier {
    if (isNull(uri) || !DoiValidator.DOI_URL_PATTERN.matcher(uri.toString()).matches()) {
      throw new IllegalArgumentException(INVALID_DOI_MESSAGE.formatted(uri));
    }
    uri = UriWrapper.fromHost(DoiConverter.DOI_HOST).addChild(uri.getPath()).getUri();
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

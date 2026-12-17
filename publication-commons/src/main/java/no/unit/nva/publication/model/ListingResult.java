package no.unit.nva.publication.model;

import static java.util.Objects.nonNull;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import nva.commons.core.JacocoGenerated;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class ListingResult<T> {

  private final List<T> databaseEntries;
  private final Map<String, AttributeValue> startMarker;
  private final boolean truncated;

  public ListingResult(
      List<T> databaseEntries, Map<String, AttributeValue> startMarker, boolean truncated) {
    this.databaseEntries = databaseEntries;
    this.startMarker = startMarker;
    this.truncated = truncated;
  }

  @JacocoGenerated
  public boolean isTruncated() {
    return truncated;
  }

  @JacocoGenerated
  public List<T> getDatabaseEntries() {
    return nonNull(databaseEntries) ? databaseEntries : Collections.emptyList();
  }

  @JacocoGenerated
  public Map<String, AttributeValue> getStartMarker() {
    return startMarker;
  }
}

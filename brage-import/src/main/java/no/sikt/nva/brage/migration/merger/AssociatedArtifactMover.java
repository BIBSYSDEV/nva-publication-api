package no.sikt.nva.brage.migration.merger;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.S3Event;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import no.unit.nva.model.Publication;
import no.unit.nva.model.associatedartifacts.AssociatedArtifact;
import no.unit.nva.model.associatedartifacts.AssociatedArtifactList;
import no.unit.nva.model.associatedartifacts.file.File;
import no.unit.nva.model.associatedartifacts.file.FileStatus;
import nva.commons.core.Environment;
import nva.commons.core.StringUtils;
import nva.commons.core.paths.UnixPath;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;

public class AssociatedArtifactMover {

  public static final String COULD_NOT_COPY_ASSOCIATED_ARTEFACT_EXCEPTION_MESSAGE =
      "Could not copy associated " + "artifact: ";
  private final S3Client s3Client;
  private final S3Event s3Event;
  private final String persistedStorageBucket;
  private final Context context;
  private final boolean assignNewFileIdentifiers;

  public AssociatedArtifactMover(S3Client s3Client, S3Event s3Event, Context context) {
    this(s3Client, s3Event, context, false);
  }

  /**
   * Creates a mover that copies files from the Brage input bucket to persisted storage.
   *
   * @param assignNewFileIdentifiers when {@code true}, each file gets an identifier derived from
   *     its Brage identifier instead of the Brage identifier itself. Used when re-importing records
   *     whose files are already attached to another publication, since a file identifier can only
   *     be used once. The derived identifier is the same on every run, so importing a record twice
   *     still fails instead of creating a duplicate publication.
   */
  public AssociatedArtifactMover(
      S3Client s3Client, S3Event s3Event, Context context, boolean assignNewFileIdentifiers) {
    this.s3Client = s3Client;
    this.s3Event = s3Event;
    this.context = context;
    this.assignNewFileIdentifiers = assignNewFileIdentifiers;
    this.persistedStorageBucket = new Environment().readEnv("NVA_PERSISTED_STORAGE_BUCKET_NAME");
  }

  public void pushAssociatedArtifactsToPersistedStorage(Publication publication) {
    publication.setAssociatedArtifacts(
        pushAssociatedArtefactsToPersistedStorageAndGetMetadata(publication));
  }

  private AssociatedArtifactList pushAssociatedArtefactsToPersistedStorageAndGetMetadata(
      Publication publication) {
    var associatedArtifacts =
        publication.getAssociatedArtifacts().stream()
            .map(this::pushAssociatedArtifactToPersistedStorage)
            .toList();
    return new AssociatedArtifactList(associatedArtifacts);
  }

  private AssociatedArtifact pushAssociatedArtifactToPersistedStorage(
      AssociatedArtifact associatedArtifact) {
    try {
      if (associatedArtifact instanceof File file) {
        var sourceKey = file.getIdentifier().toString();
        var identifier = createIdentifier(file);

        S3MultipartCopier.fromSourceKey(getObjectKeyPath() + sourceKey)
            .sourceBucket(getSourceBucket())
            .destinationKey(identifier.toString())
            .destinationBucket(persistedStorageBucket)
            .copy(s3Client, context);

        return extractMimeTypeAndSize(file, identifier);
      } else {
        return associatedArtifact;
      }
    } catch (Exception e) {
      throw new AssociatedArtifactException(
          COULD_NOT_COPY_ASSOCIATED_ARTEFACT_EXCEPTION_MESSAGE + associatedArtifact, e);
    }
  }

  private UUID createIdentifier(File file) {
    return assignNewFileIdentifiers
        ? UUID.nameUUIDFromBytes(file.getIdentifier().toString().getBytes(StandardCharsets.UTF_8))
        : file.getIdentifier();
  }

  private File extractMimeTypeAndSize(File file, UUID identifier) {
    var headObjectResponse = s3Client.headObject(createHeadObjectRequest(identifier.toString()));
    var size = headObjectResponse.contentLength();
    var mimeType = headObjectResponse.contentType();
    return buildFile(file, identifier, mimeType, size);
  }

  private static File buildFile(File file, UUID identifier, String mimeType, Long size) {
    var builder =
        File.builder()
            .withName(file.getName())
            .withIdentifier(identifier)
            .withLicense(file.getLicense())
            .withPublisherVersion(file.getPublisherVersion())
            .withEmbargoDate(file.getEmbargoDate().orElse(null))
            .withMimeType(mimeType)
            .withSize(size)
            .withLegalNote(file.getLegalNote())
            .withUploadDetails(file.getUploadDetails());
    if (FileStatus.from(file) == FileStatus.HIDDEN) {
      return builder.buildHiddenFile();
    } else {
      return builder.buildOpenFile();
    }
  }

  private HeadObjectRequest createHeadObjectRequest(String objectKey) {
    return HeadObjectRequest.builder().bucket(persistedStorageBucket).key(objectKey).build();
  }

  private String getSourceBucket() {
    return s3Event.getRecords().getFirst().getS3().getBucket().getName();
  }

  private String getObjectKeyPath() {
    var directory = UnixPath.of(getRecordObjectKey()).getParent();
    return directory.map(unixPath -> unixPath + "/").orElse(StringUtils.EMPTY_STRING);
  }

  private String getRecordObjectKey() {
    return s3Event.getRecords().getFirst().getS3().getObject().getKey();
  }
}

package no.unit.nva.publication.create;

import static no.unit.nva.publication.PublicationServiceConfig.DEFAULT_DYNAMODB_CLIENT;
import static no.unit.nva.publication.PublicationServiceConfig.DEFAULT_S3_CLIENT;

import java.time.Clock;
import no.unit.nva.publication.scopusmapping.adapter.dynamodb.DynamoDbScopusMappingRepository;
import no.unit.nva.publication.scopusmapping.application.ScopusMappingService;
import no.unit.nva.publication.service.impl.ResourceService;
import no.unit.nva.publication.service.impl.TicketService;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import software.amazon.awssdk.services.s3.S3Client;

public record ImportCandidateHandlerConfigs(
    String persistedStorageBucket,
    String importCandidateStorageBucket,
    ResourceService importCandidateService,
    ResourceService publicationService,
    TicketService ticketService,
    S3Client s3Client,
    ScopusMappingService scopusMappingService) {

  public static final String NVA_PERSISTED_STORAGE_BUCKET_NAME =
      "NVA_PERSISTED_STORAGE_BUCKET_NAME";
  public static final String IMPORT_CANDIDATES_STORAGE_BUCKET = "IMPORT_CANDIDATES_STORAGE_BUCKET";
  public static final String IMPORT_CANDIDATES_TABLE_NAME = "IMPORT_CANDIDATES_TABLE_NAME";
  public static final String RESOURCE_TABLE_NAME = "TABLE_NAME";

  @JacocoGenerated
  public static ImportCandidateHandlerConfigs getDefaultsConfigs() {
    var environment = new Environment();
    var importCandidatesTableName = environment.readEnv(IMPORT_CANDIDATES_TABLE_NAME);
    return new ImportCandidateHandlerConfigs(
        environment.readEnv(NVA_PERSISTED_STORAGE_BUCKET_NAME),
        environment.readEnv(IMPORT_CANDIDATES_STORAGE_BUCKET),
        ResourceService.defaultService(importCandidatesTableName),
        ResourceService.defaultService(environment.readEnv(RESOURCE_TABLE_NAME)),
        TicketService.defaultService(),
        DEFAULT_S3_CLIENT,
        new ScopusMappingService(
            new DynamoDbScopusMappingRepository(DEFAULT_DYNAMODB_CLIENT, importCandidatesTableName),
            Clock.systemUTC()));
  }
}

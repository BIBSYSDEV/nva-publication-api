package no.sikt.nva.scopus.conversion.model;

import no.sikt.nva.scopus.conversion.model.cristin.CristinPerson;

public record CristinPersonContainer(
    AuthorIdentifiers authorIdentifiers, CristinPerson cristinPerson) {}

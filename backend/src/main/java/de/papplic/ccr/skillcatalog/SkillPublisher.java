package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.CreateSkillRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;

import java.util.function.Consumer;

/**
 * The only way to bring a new skill into the catalog. Personal scopes publish right away. Every shared scope gets a
 * submission instead, which somebody else has to approve.
 */
public interface SkillPublisher {

    default SkillPublicationDto publish(TprPrincipal principal, CreateSkillRequest request) {
        return publish(principal, request, created -> { });
    }

    /**
     * @param onCreated records the result at its origin. For a submission it runs in the same transaction, so a
     *                  failure leaves no submission behind.
     */
    SkillPublicationDto publish(TprPrincipal principal, CreateSkillRequest request, Consumer<SkillPublicationDto> onCreated);
}

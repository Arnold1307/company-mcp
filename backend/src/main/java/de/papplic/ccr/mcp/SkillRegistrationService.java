package de.papplic.ccr.mcp;

import de.papplic.ccr.catalog.ItemType;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.resolution.TprResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * Computes the dynamic set of "skills" of a given catalog {@link ItemType} for a principal,
 * on top of the protocol-free {@link TprResolver} effective set.
 * <p>
 * This service is deliberately <em>protocol-agnostic</em>: it returns raw
 * {@link ResolvedItem}s and knows nothing about MCP prompt/resource shapes. The MCP
 * adapters ({@link PromptSkillAdapter} for PROMPT items, and — in a later task — a
 * resource adapter for RESOURCE items) map these into their respective MCP primitives.
 * Keeping the "which items does this principal effectively see, of this type" logic here
 * gives both adapters a single reusable registration seam.
 */
@Service
@RequiredArgsConstructor
public class SkillRegistrationService {

    private final TprResolver resolver;

    /**
     * The effective PROMPT-type items for the principal in the given project context,
     * i.e. the set that backs {@code prompts/list}.
     */
    public List<ResolvedItem> resolvePromptSkills(UUID tenantId, UUID userId, UUID projectId) {
        return resolveByType(tenantId, userId, projectId, ItemType.PROMPT);
    }

    /**
     * The effective RESOURCE-type items for the principal in the given project context,
     * i.e. the set that backs {@code resources/list}.
     */
    public List<ResolvedItem> resolveResourceSkills(UUID tenantId, UUID userId, UUID projectId) {
        return resolveByType(tenantId, userId, projectId, ItemType.RESOURCE);
    }

    /**
     * Generic seam: the effective set filtered to a single {@link ItemType}. Task 8 (resources)
     * reuses this with {@link ItemType#RESOURCE}.
     */
    public List<ResolvedItem> resolveByType(UUID tenantId, UUID userId, UUID projectId, ItemType type) {
        return resolver.resolve(tenantId, userId, projectId).stream()
                .filter(item -> item.type() == type)
                .toList();
    }

    /**
     * Look up a single effective PROMPT skill by exact name, mirroring {@code load_skill}'s
     * name lookup semantics: a name that is not part of the principal's effective PROMPT set
     * (wrong tenant, not in scope, opted-out, or not a PROMPT) yields {@link NoSuchElementException}.
     */
    public ResolvedItem findPromptSkill(UUID tenantId, UUID userId, UUID projectId, String name) {
        return resolvePromptSkills(tenantId, userId, projectId).stream()
                .filter(item -> item.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException(
                        "Prompt '" + name + "' not found in effective set"));
    }

    /**
     * Look up a single effective RESOURCE skill by exact name. Unlike
     * {@link #findPromptSkill}, a miss is returned as an empty {@link Optional} rather than an
     * exception: {@code resources/read} treats an unknown URI as a graceful miss (see
     * {@link ResourceSkillAdapter}).
     */
    public Optional<ResolvedItem> findResourceSkill(UUID tenantId, UUID userId, UUID projectId, String name) {
        return resolveResourceSkills(tenantId, userId, projectId).stream()
                .filter(item -> item.name().equals(name))
                .findFirst();
    }
}

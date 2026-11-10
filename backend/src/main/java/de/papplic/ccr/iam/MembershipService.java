package de.papplic.ccr.iam;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Member and role management within one tenant.
 *
 * <p>Callers must run inside a transaction with the tenant RLS context active and must have
 * performed the tenant ADMIN check ({@link TenantAdminGuard}). On top of RLS, every lookup is
 * filtered by {@code tenantId} explicitly: a user or scope of another tenant is reported as
 * not found (404), never as forbidden, so the API is no existence oracle.
 */
@Service
@RequiredArgsConstructor
public class MembershipService {

    static final int USER_SEARCH_LIMIT = 20;

    private final RoleBindingRepository roleBindingRepo;
    private final AppUserRepository userRepo;
    private final ProjectRepository projectRepo;
    private final ResolutionCache resolutionCache;
    private final AuditEventService auditEventService;

    /** A role binding together with the user it belongs to. */
    public record Member(RoleBinding binding, AppUser user) {}

    public List<Member> listMembers(UUID tenantId) {
        Map<UUID, AppUser> users = userRepo.findByTenantId(tenantId).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return roleBindingRepo.findByTenantId(tenantId).stream()
                .filter(rb -> users.containsKey(rb.getUserId()))
                .map(rb -> new Member(rb, users.get(rb.getUserId())))
                .toList();
    }

    /** Case-insensitive contains search on username or email, at most {@value #USER_SEARCH_LIMIT} results. */
    public List<AppUser> searchUsers(UUID tenantId, String query) {
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        String pattern = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return userRepo.search(tenantId, pattern, PageRequest.of(0, USER_SEARCH_LIMIT));
    }

    /**
     * Grants {@code role} on the given scope. Idempotent: an existing binding for
     * (user, scope type, scope id) is updated in place, otherwise a new one is inserted.
     *
     * @throws NoSuchElementException if the user or the scope does not belong to the tenant
     * @throws IllegalStateException  if this would downgrade the last tenant ADMIN
     */
    public Member setRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId, Role role) {
        return setRole(tenantId, userId, scopeType, scopeId, role, null);
    }

    public Member setRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId, Role role, UUID actorId) {
        AppUser user = requireUser(tenantId, userId);
        requireScope(tenantId, scopeType, scopeId);

        var existing = roleBindingRepo.findByTenantIdAndUserIdAndScopeTypeAndScopeId(tenantId, userId, scopeType, scopeId);
        if (existing.isPresent() && role != Role.ADMIN) {
            requireNotLastTenantAdmin(tenantId, existing.get());
        }

        RoleBinding binding = existing.orElseGet(() -> {
            var rb = new RoleBinding();
            rb.setTenantId(tenantId);
            rb.setUserId(userId);
            rb.setScopeType(scopeType);
            rb.setScopeId(scopeId);
            return rb;
        });
        binding.setRole(role);
        binding = roleBindingRepo.saveAndFlush(binding);
        invalidateAfterCommit(tenantId, userId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "ROLE_SET", "MEMBERSHIP", userId,
                    Map.of("userId", userId.toString(), "scopeType", scopeType.name(),
                            "scopeId", scopeId.toString(), "role", role.name()));
        }
        return new Member(binding, user);
    }

    /**
     * Removes the binding for (user, scope type, scope id).
     *
     * @throws NoSuchElementException if the user, the scope or the binding does not exist in the tenant
     * @throws IllegalStateException  if the binding is the last tenant ADMIN
     */
    public void removeRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId) {
        removeRole(tenantId, userId, scopeType, scopeId, null);
    }

    public void removeRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId, UUID actorId) {
        requireUser(tenantId, userId);
        requireScope(tenantId, scopeType, scopeId);

        RoleBinding binding = roleBindingRepo.findByTenantIdAndUserIdAndScopeTypeAndScopeId(tenantId, userId, scopeType, scopeId)
                .orElseThrow(() -> new NoSuchElementException("Role binding not found"));
        requireNotLastTenantAdmin(tenantId, binding);

        roleBindingRepo.delete(binding);
        roleBindingRepo.flush();
        invalidateAfterCommit(tenantId, userId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "ROLE_REMOVED", "MEMBERSHIP", userId,
                    Map.of("userId", userId.toString(), "scopeType", scopeType.name(),
                            "scopeId", scopeId.toString(), "role", binding.getRole().name()));
        }
    }

    private AppUser requireUser(UUID tenantId, UUID userId) {
        return userRepo.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));
    }

    private void requireScope(UUID tenantId, ScopeType scopeType, UUID scopeId) {
        switch (scopeType) {
            case TENANT -> {
                if (!tenantId.equals(scopeId)) {
                    throw new NoSuchElementException("Tenant not found: " + scopeId);
                }
            }
            case PROJECT -> projectRepo.findById(scopeId)
                    .filter(p -> tenantId.equals(p.getTenantId()))
                    .orElseThrow(() -> new NoSuchElementException("Project not found: " + scopeId));
            default -> throw new IllegalArgumentException("scopeType must be TENANT or PROJECT");
        }
    }

    /**
     * Rejects removing or downgrading {@code binding} if it is the tenant's only TENANT-scoped
     * ADMIN binding. The admin bindings are locked first, so concurrent demotions serialize.
     */
    private void requireNotLastTenantAdmin(UUID tenantId, RoleBinding binding) {
        if (binding.getScopeType() != ScopeType.TENANT || binding.getRole() != Role.ADMIN) {
            return;
        }
        var admins = roleBindingRepo.findAllByTenantIdAndScopeTypeAndScopeIdAndRole(
                tenantId, ScopeType.TENANT, tenantId, Role.ADMIN);
        boolean otherAdminLeft = admins.stream().anyMatch(rb -> !rb.getId().equals(binding.getId()));
        if (!otherAdminLeft) {
            throw new IllegalStateException(
                    "Cannot remove or downgrade the last tenant ADMIN; grant ADMIN to another member first");
        }
    }

    /** Drops cached effective sets of the user once the change is committed (immediately without a transaction). */
    private void invalidateAfterCommit(UUID tenantId, UUID userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    resolutionCache.invalidateUser(tenantId, userId);
                }
            });
        } else {
            resolutionCache.invalidateUser(tenantId, userId);
        }
    }
}

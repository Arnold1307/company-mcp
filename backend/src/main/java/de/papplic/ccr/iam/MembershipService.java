package de.papplic.ccr.iam;

import de.papplic.ccr.portal.dto.MemberResponse;
import de.papplic.ccr.portal.dto.UserSummary;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MembershipService {

    private final RoleBindingRepository roleBindingRepository;
    private final AppUserRepository appUserRepository;
    private final ProjectRepository projectRepository;
    private final TenantContext tenantContext;
    private final ResolutionCache resolutionCache;

    @Transactional(readOnly = true)
    public List<MemberResponse> listMembers(UUID tenantId) {
        tenantContext.activate(tenantId);
        List<RoleBinding> bindings = roleBindingRepository.findByTenantId(tenantId);
        Map<UUID, AppUser> usersById = appUserRepository.findByTenantId(tenantId).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity(), (a, b) -> a));

        return bindings.stream()
                .map(rb -> {
                    AppUser user = usersById.get(rb.getUserId());
                    return new MemberResponse(
                            rb.getUserId(),
                            user != null ? user.getUsername() : null,
                            user != null ? user.getEmail() : null,
                            rb.getScopeType().name(),
                            rb.getScopeId(),
                            rb.getRole().name()
                    );
                })
                .sorted(Comparator.comparing(MemberResponse::username, Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparing(MemberResponse::scopeType)
                        .thenComparing(MemberResponse::role))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UserSummary> searchUsers(UUID tenantId, String query) {
        tenantContext.activate(tenantId);
        List<AppUser> users;
        if (query == null || query.isBlank()) {
            users = appUserRepository.findByTenantId(tenantId);
        } else {
            users = appUserRepository.searchByTenantIdAndQuery(tenantId, query.trim());
        }
        return users.stream()
                .map(u -> new UserSummary(u.getId(), u.getUsername(), u.getEmail()))
                .sorted(Comparator.comparing(UserSummary::username, String::compareToIgnoreCase))
                .toList();
    }

    @Transactional
    public MemberResponse setRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId, Role role) {
        tenantContext.activate(tenantId);

        // Validate user belongs to this tenant
        AppUser user = appUserRepository.findById(userId)
                .filter(u -> tenantId.equals(u.getTenantId()))
                .orElseThrow(() -> new NoSuchElementException("User not found in tenant: " + userId));

        // Validate scope belongs to this tenant
        validateScope(tenantId, scopeType, scopeId);

        // Find existing binding if present
        Optional<RoleBinding> existingOpt = roleBindingRepository.findByUserIdAndScopeTypeAndScopeId(userId, scopeType, scopeId);

        // If existing is TENANT ADMIN and we're changing role to non-ADMIN, check last admin protection
        if (existingOpt.isPresent()) {
            RoleBinding existing = existingOpt.get();
            if (existing.getScopeType() == ScopeType.TENANT && existing.getRole() == Role.ADMIN && role != Role.ADMIN) {
                long adminCount = roleBindingRepository.countByTenantIdAndScopeTypeAndRole(tenantId, ScopeType.TENANT, Role.ADMIN);
                if (adminCount <= 1) {
                    throw new IllegalStateException("Cannot downgrade the last tenant admin");
                }
            }
            existing.setRole(role);
            RoleBinding saved = roleBindingRepository.save(existing);
            resolutionCache.invalidateUser(tenantId, userId);
            return new MemberResponse(
                    saved.getUserId(),
                    user.getUsername(),
                    user.getEmail(),
                    saved.getScopeType().name(),
                    saved.getScopeId(),
                    saved.getRole().name()
            );
        }

        RoleBinding binding = new RoleBinding();
        binding.setTenantId(tenantId);
        binding.setUserId(userId);
        binding.setScopeType(scopeType);
        binding.setScopeId(scopeId);
        binding.setRole(role);

        RoleBinding saved = roleBindingRepository.save(binding);
        resolutionCache.invalidateUser(tenantId, userId);
        return new MemberResponse(
                saved.getUserId(),
                user.getUsername(),
                user.getEmail(),
                saved.getScopeType().name(),
                saved.getScopeId(),
                saved.getRole().name()
        );
    }

    @Transactional
    public void removeRole(UUID tenantId, UUID userId, ScopeType scopeType, UUID scopeId) {
        tenantContext.activate(tenantId);

        // Validate user belongs to this tenant
        appUserRepository.findById(userId)
                .filter(u -> tenantId.equals(u.getTenantId()))
                .orElseThrow(() -> new NoSuchElementException("User not found in tenant: " + userId));

        Optional<RoleBinding> existingOpt = roleBindingRepository.findByUserIdAndScopeTypeAndScopeId(userId, scopeType, scopeId);
        if (existingOpt.isEmpty()) {
            return;
        }

        RoleBinding binding = existingOpt.get();
        if (binding.getScopeType() == ScopeType.TENANT && binding.getRole() == Role.ADMIN) {
            long adminCount = roleBindingRepository.countByTenantIdAndScopeTypeAndRole(tenantId, ScopeType.TENANT, Role.ADMIN);
            if (adminCount <= 1) {
                throw new IllegalStateException("Cannot remove the last tenant admin");
            }
        }

        roleBindingRepository.delete(binding);
        resolutionCache.invalidateUser(tenantId, userId);
    }

    private void validateScope(UUID tenantId, ScopeType scopeType, UUID scopeId) {
        if (scopeType == ScopeType.TENANT) {
            if (!tenantId.equals(scopeId)) {
                throw new NoSuchElementException("Tenant not found: " + scopeId);
            }
        } else if (scopeType == ScopeType.PROJECT) {
            projectRepository.findById(scopeId)
                    .filter(p -> tenantId.equals(p.getTenantId()))
                    .orElseThrow(() -> new NoSuchElementException("Project not found: " + scopeId));
        }
    }
}

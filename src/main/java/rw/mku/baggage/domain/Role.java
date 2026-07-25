package rw.mku.baggage.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Operational roles, each a fixed bundle of {@link Permission}s.
 *
 * <p>The permission sets are built once at class-initialisation time and exposed unmodifiable,
 * so no caller can widen its own rights at runtime. Least privilege is deliberate: handlers and
 * couriers can move bags but never release them, agents can release only after standard
 * verification, and only supervisors can approve an exception.</p>
 */
public enum Role {

    PASSENGER_SERVICE_AGENT("Passenger Service Agent", EnumSet.of(
            Permission.CASE_CREATE,
            Permission.CASE_VIEW,
            Permission.CASE_UPDATE,
            Permission.CUSTODY_VIEW,
            Permission.RELEASE_STANDARD,
            Permission.DELIVERY_ASSIGN,
            Permission.REPORT_VIEW)),

    BAGGAGE_HANDLER("Baggage Handler", EnumSet.of(
            Permission.CASE_VIEW,
            Permission.SCAN_SUBMIT,
            Permission.CUSTODY_VIEW,
            Permission.CUSTODY_TRANSFER)),

    COURIER("Courier", EnumSet.of(
            Permission.CASE_VIEW,
            Permission.SCAN_SUBMIT,
            Permission.CUSTODY_VIEW,
            Permission.CUSTODY_TRANSFER,
            Permission.DELIVERY_COMPLETE)),

    SUPERVISOR("Supervisor", EnumSet.of(
            Permission.CASE_VIEW,
            Permission.CASE_UPDATE,
            Permission.CASE_CLOSE,
            Permission.SCAN_SUBMIT,
            Permission.CUSTODY_VIEW,
            Permission.CUSTODY_TRANSFER,
            Permission.RELEASE_STANDARD,
            Permission.RELEASE_EXCEPTIONAL_APPROVE,
            Permission.DELIVERY_ASSIGN,
            Permission.DELIVERY_COMPLETE,
            Permission.REPORT_VIEW,
            Permission.REPORT_EXPORT,
            Permission.AUDIT_VIEW)),

    ADMINISTRATOR("Administrator", EnumSet.allOf(Permission.class));

    private final String label;
    private final Set<Permission> permissions;

    Role(String label, EnumSet<Permission> permissions) {
        this.label = label;
        this.permissions = Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }

    public String label() {
        return label;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public boolean has(Permission permission) {
        return permissions.contains(permission);
    }

    /** True when this role may reach the supervisor web dashboard at all. */
    public boolean canUseDashboard() {
        return has(Permission.REPORT_VIEW);
    }

    public static Role parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Role is required");
        }
        return valueOf(raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_'));
    }
}

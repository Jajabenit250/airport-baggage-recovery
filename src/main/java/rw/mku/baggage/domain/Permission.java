package rw.mku.baggage.domain;

/**
 * Atomic authorisation unit. Roles are bundles of permissions; every guarded operation names a
 * permission rather than a role, so adding a role never means editing service code.
 */
public enum Permission {

    CASE_CREATE("Register a new baggage case"),
    CASE_VIEW("View baggage cases and their history"),
    CASE_UPDATE("Correct case details and change search priority"),
    CASE_CLOSE("Close or write off a case"),

    SCAN_SUBMIT("Submit tag scan events from a terminal or storage zone"),

    CUSTODY_VIEW("View the chain of custody"),
    CUSTODY_TRANSFER("Accept or hand over custody of a bag"),

    RELEASE_STANDARD("Release a bag after standard passenger verification"),
    RELEASE_EXCEPTIONAL_APPROVE("Approve an exceptional release without full verification"),

    DELIVERY_ASSIGN("Assign a delivery task to a courier"),
    DELIVERY_COMPLETE("Mark a delivery task delivered or failed"),

    REPORT_VIEW("View recovery statistics"),
    REPORT_EXPORT("Export authorised CSV reports"),

    AUDIT_VIEW("Read the audit trail"),
    USER_MANAGE("Create, disable and re-role user accounts");

    private final String description;

    Permission(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}

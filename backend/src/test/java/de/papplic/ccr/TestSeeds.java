package de.papplic.ccr;

import java.util.UUID;

public final class TestSeeds {

    // Tokens (raw values for test authentication)
    public static final String ALICE_TOKEN = "ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    public static final String BOB_TOKEN   = "ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    public static final String CAROL_TOKEN = "ccr_cccccccccccccccccccccccccccccccccccccccc";

    // Tenant
    public static final UUID TENANT_PAPPLIC = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");

    // Projects
    public static final UUID PROJECT_DEMO_SHOP  = UUID.fromString("b2b2b2b2-0000-4000-8000-000000000001");
    public static final UUID PROJECT_BACKEND_API = UUID.fromString("b2b2b2b2-0000-4000-8000-000000000002");

    // Users
    public static final UUID USER_ALICE = UUID.fromString("c3c3c3c3-0000-4000-8000-000000000001");
    public static final UUID USER_BOB   = UUID.fromString("c3c3c3c3-0000-4000-8000-000000000002");
    public static final UUID USER_CAROL = UUID.fromString("c3c3c3c3-0000-4000-8000-000000000003");

    // Items
    public static final UUID ITEM_COMPANY_STYLE_GUIDE_TENANT = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000001");
    public static final UUID ITEM_SECURITY_SCANNER           = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000002");
    public static final UUID ITEM_EXPERIMENTAL_LINTER_TENANT = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000003");
    public static final UUID ITEM_CODE_FORMATTER_TENANT      = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000004");
    public static final UUID ITEM_SHOP_DEPLOY                = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000005");
    public static final UUID ITEM_CODE_FORMATTER_PROJECT     = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000006");
    public static final UUID ITEM_CAROL_SNIPPET              = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000007");
    public static final UUID ITEM_STYLE_GUIDE_BOB_USER       = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000008");
    public static final UUID ITEM_EXPERIMENTAL_LINTER_PROJECT = UUID.fromString("f6f6f6f6-0000-4000-8000-000000000009");

    // Versions
    public static final UUID VERSION_COMPANY_STYLE_GUIDE      = UUID.fromString("17171717-0000-4000-8000-000000000001");
    public static final UUID VERSION_SECURITY_SCANNER         = UUID.fromString("17171717-0000-4000-8000-000000000002");
    public static final UUID VERSION_CODE_FORMATTER_PROJECT   = UUID.fromString("17171717-0000-4000-8000-000000000006");

    private TestSeeds() {}
}

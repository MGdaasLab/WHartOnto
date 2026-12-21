package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.UserAccount;

import java.util.UUID;

/** Fixtures shared by authentication strategy tests. */
final class LocalIdentityViews {
    static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID IDENTITY_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    private LocalIdentityViews() {
    }

    static LocalIdentityView of(String hash, String algorithm, boolean forceChange) {
        return new LocalIdentityView(
                USER_ID, IDENTITY_ID, "admin", hash, algorithm, forceChange,
                "SYSTEM_ADMIN", 3);
    }

    static UserAccount user(String username) {
        UserAccount user = new UserAccount();
        user.setId(USER_ID);
        user.setUsername(username);
        user.setStatus("ACTIVE");
        user.setSecurityVersion(3);
        return user;
    }
}

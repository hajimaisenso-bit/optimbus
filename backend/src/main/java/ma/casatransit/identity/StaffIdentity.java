package ma.casatransit.identity;

import java.util.UUID;

/** Staff identity exposed to authenticated application modules without credential data. */
public interface StaffIdentity {
    UUID staffId();
}

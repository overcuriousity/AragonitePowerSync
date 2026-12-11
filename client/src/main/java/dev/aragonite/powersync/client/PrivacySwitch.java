package dev.aragonite.powersync.client;

import org.json.JSONObject;

/** The firmware switch: the server allowance first, then the device. */
final class PrivacySwitch {
    interface Server { void access(JSONObject body) throws Exception; }
    interface Device { void apply(boolean allowed) throws Exception; }

    private PrivacySwitch() {}

    /** Server first; on device failure revert the server flag (best effort) and rethrow. */
    static void setFirmware(boolean allowed, Server server, Device device) throws Exception {
        server.access(new JSONObject().put("firmware", allowed));
        try {
            device.apply(allowed);
        } catch (Exception e) {
            try {
                server.access(new JSONObject().put("firmware", !allowed));
            } catch (Exception revert) {
                e.addSuppressed(revert);
            }
            throw e;
        }
    }
}

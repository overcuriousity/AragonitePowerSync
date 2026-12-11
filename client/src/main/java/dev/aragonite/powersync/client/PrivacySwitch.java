package dev.aragonite.powersync.client;

import org.json.JSONObject;

/** The firmware switch: the server allowance first, then the app's saved choice, then the device. */
final class PrivacySwitch {
    interface Server { void access(JSONObject body) throws Exception; }
    interface Device { void apply(boolean allowed) throws Exception; }
    /** The app's persisted choice; saved before the device step so a crash never leaves it behind. */
    interface Store {
        boolean get() throws Exception;
        void set(boolean allowed) throws Exception;
    }

    private PrivacySwitch() {}

    /** A server without {@code /device/access} answers 404, 405 or 501 (an old server): say to update it, not "HTTP 404". */
    static UserError accessError(UserError e) {
        boolean missing = e.message == R.string.error_server_http_status && e.args.length == 1
            && (Integer.valueOf(404).equals(e.args[0]) || Integer.valueOf(405).equals(e.args[0])
                || Integer.valueOf(501).equals(e.args[0]));
        return missing ? new UserError(R.string.error_server_lacks_privacy_switches) : e;
    }

    /** Server first; on device failure revert the server flag (best effort) and rethrow. */
    static void setFirmware(boolean allowed, Server server, Device device) throws Exception {
        setFirmware(allowed, server, null, device);
    }

    /** Server, then the saved choice, then the device. On failure after the server call the saved
     * choice and then the server flag are reverted to the previous value (both best effort) and the original
     * error rethrown. Without a store the previous value is taken to be {@code !allowed}. */
    static void setFirmware(boolean allowed, Server server, Store store, Device device) throws Exception {
        server.access(new JSONObject().put("firmware", allowed));
        boolean previous = !allowed;
        boolean saved = false;
        try {
            if (store != null) {
                previous = store.get();
                store.set(allowed);
                saved = true;
            }
            device.apply(allowed);
        } catch (Exception e) {
            if (saved) {
                try {
                    store.set(previous);
                } catch (Exception restore) {
                    e.addSuppressed(restore);
                }
            }
            try {
                server.access(new JSONObject().put("firmware", previous));
            } catch (Exception revert) {
                e.addSuppressed(revert);
            }
            throw e;
        }
    }
}

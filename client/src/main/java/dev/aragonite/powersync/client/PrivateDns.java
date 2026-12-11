package dev.aragonite.powersync.client;

import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

// Private DNS policy for the "Block BOOX on this tablet" switch. Pure: it sees the device only
// through Settings, and never touches the server or the network.
final class PrivateDns {
  static final String MODE = "private_dns_mode";
  static final String SPECIFIER = "private_dns_specifier";
  static final String HOSTNAME = "hostname";

  interface Settings {
    String get(String key);

    void put(String key, String value) throws Exception;

    boolean canWrite();
  }

  enum Live { BLOCKER, OTHER }

  enum Restore { RESTORED, LEFT_CHANGED, NEEDS_MANUAL, NOTHING_SAVED }

  private PrivateDns() {}

  static String host(String input) throws UserError {
    String h = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
    if (h.isEmpty() || h.length() > 253) throw new UserError(R.string.error_private_dns_host);
    String[] labels = h.split("\\.", -1);
    if (labels.length < 2) throw new UserError(R.string.error_private_dns_host);
    for (String l : labels) {
      if (!l.matches("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")) {
        throw new UserError(R.string.error_private_dns_host);
      }
    }
    return h;
  }

  static JSONObject saved(Settings s, String host) throws JSONException {
    String mode = s.get(MODE), specifier = s.get(SPECIFIER);
    return new JSONObject()
        .put("mode", mode == null ? JSONObject.NULL : mode)
        .put("specifier", specifier == null ? JSONObject.NULL : specifier)
        .put("host", host);
  }

  static Live live(Settings s, String host) {
    String specifier = s.get(SPECIFIER);
    return HOSTNAME.equals(s.get(MODE)) && specifier != null && host != null
            && specifier.equalsIgnoreCase(host)
        ? Live.BLOCKER
        : Live.OTHER;
  }

  static void enable(Settings s, String host) throws Exception {
    s.put(SPECIFIER, host);
    s.put(MODE, HOSTNAME);
    if (!HOSTNAME.equals(s.get(MODE)) || !host.equals(s.get(SPECIFIER))) {
      throw new UserError(R.string.error_private_dns_readback);
    }
  }

  static Restore restore(Settings s, JSONObject saved) throws Exception {
    if (saved == null) return Restore.NOTHING_SAVED;
    if (live(s, saved.optString("host", null)) == Live.OTHER) return Restore.LEFT_CHANGED;
    if (!s.canWrite()) return Restore.NEEDS_MANUAL;
    String mode = saved.isNull("mode") ? null : saved.getString("mode");
    String specifier = saved.isNull("specifier") ? null : saved.getString("specifier");
    if (HOSTNAME.equals(mode)) {
      s.put(SPECIFIER, specifier);
      s.put(MODE, mode);
    } else {
      s.put(MODE, mode);
      s.put(SPECIFIER, specifier);
    }
    if (!java.util.Objects.equals(mode, s.get(MODE))
        || !java.util.Objects.equals(specifier, s.get(SPECIFIER))) {
      throw new UserError(R.string.error_private_dns_readback);
    }
    return Restore.RESTORED;
  }

  static boolean isServerResolver(String host, String serverResolverHost) {
    return host != null && serverResolverHost != null && !host.isEmpty()
        && !serverResolverHost.isEmpty() && host.equalsIgnoreCase(serverResolverHost);
  }
}

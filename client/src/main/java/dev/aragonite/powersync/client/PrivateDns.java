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

  /** The saved values ({@code baseline.privateDns}); {@code set(null)} removes them. */
  interface Saved {
    JSONObject get() throws Exception;

    void set(JSONObject value) throws Exception;
  }

  private PrivateDns() {}

  static String host(String input) throws UserError {
    String h = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
    if (h.isEmpty() || h.length() > 253) throw new UserError(R.string.error_private_dns_host);
    String[] labels = h.split("\\.", -1);
    if (labels.length < 2) throw new UserError(R.string.error_private_dns_host);
    // Android's Private DNS needs a hostname its TLS certificate names: an IP address
    // (all-digit top label, e.g. 9.9.9.9) fails validation and leaves the tablet without DNS.
    if (labels[labels.length - 1].matches("[0-9]+")) throw new UserError(R.string.error_private_dns_host);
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

  /**
   * Like {@link #restore}, but a restore that throws partway is reported as NEEDS_MANUAL, so
   * callers keep the saved values and show the manual steps. It does not repair the
   * half-written settings; the owner's manual undo (or a later retry) does.
   */
  static Restore restoreOrManual(Settings s, JSONObject saved) {
    try {
      return restore(s, saved);
    } catch (Exception e) {
      return Restore.NEEDS_MANUAL;
    }
  }

  /**
   * Saves the current values before any write (or, when a blocker is already on, keeps the
   * original values and updates only the host), then enables. On failure, every value
   * PowerSync just wrote that is still live is put back to what the tablet held right before
   * this attempt; if that brings the tablet back exactly, the saved values are put back too.
   * Otherwise the new saved values stay, so Off can still undo the new host. Returns the saved
   * values.
   */
  static JSONObject turnOn(Settings s, Saved b, String host) throws Exception {
    JSONObject previous = b.get();
    String modeBefore = s.get(MODE), specifierBefore = s.get(SPECIFIER);
    JSONObject next =
        previous == null ? saved(s, host) : new JSONObject(previous.toString()).put("host", host);
    b.set(next);
    try {
      enable(s, host);
    } catch (Exception e) {
      try {
        if (rollBack(s, host, modeBefore, specifierBefore)) b.set(previous);
      } catch (Exception r) {
        e.addSuppressed(r);
      }
      throw e;
    }
    return next;
  }

  /** Undoes only PowerSync's own writes of this attempt. True when the tablet is back exactly. */
  private static boolean rollBack(Settings s, String host, String modeBefore, String specifierBefore)
      throws Exception {
    if (s.canWrite()) {
      boolean modeWritten = HOSTNAME.equals(s.get(MODE)) && !HOSTNAME.equals(modeBefore);
      boolean specifierWritten =
          host.equals(s.get(SPECIFIER)) && !java.util.Objects.equals(host, specifierBefore);
      // Mode first, so the tablet never sits in hostname mode with a specifier being undone.
      if (modeWritten) s.put(MODE, modeBefore);
      if (specifierWritten) s.put(SPECIFIER, specifierBefore);
    }
    return java.util.Objects.equals(modeBefore, s.get(MODE))
        && java.util.Objects.equals(specifierBefore, s.get(SPECIFIER));
  }

  /** What Resume needs: the blocker host and the exact values Suspend's restore wrote. */
  interface ResumeRecord {
    /** {@code {"host","mode","specifier"}} (the shape of the saved values), or null. */
    JSONObject get() throws Exception;

    /** {@code set(null)} removes the record. */
    void set(JSONObject value) throws Exception;
  }

  interface Enabler {
    void enable(String host) throws Exception;
  }

  /** True when Private DNS holds exactly the mode and specifier in {@code values}. */
  static boolean liveEquals(Settings s, JSONObject values) {
    if (values == null || !values.has("mode") || !values.has("specifier")) return false;
    String mode = values.isNull("mode") ? null : values.optString("mode");
    String specifier = values.isNull("specifier") ? null : values.optString("specifier");
    return java.util.Objects.equals(mode, s.get(MODE))
        && java.util.Objects.equals(specifier, s.get(SPECIFIER));
  }

  /**
   * Suspend's Private DNS step. The record is saved before the restore, so a crash right after
   * an exact restore still resumes the blocker: the retry finds the record and Private DNS
   * holding exactly the saved values, and counts that as restored. Any other outcome (a manual
   * change, or a restore that needs the manual steps) drops the record again.
   */
  static Restore suspendRestore(Settings s, JSONObject saved, ResumeRecord record)
      throws Exception {
    if (saved == null) return Restore.NOTHING_SAVED;
    JSONObject earlier = record.get();
    boolean alreadyRestored =
        earlier != null
            && saved.optString("host").equals(earlier.optString("host"))
            && liveEquals(s, earlier)
            && liveEquals(s, saved);
    record.set(new JSONObject(saved.toString()));
    Restore r = restoreOrManual(s, saved);
    if (r == Restore.LEFT_CHANGED && alreadyRestored) r = Restore.RESTORED;
    if (r != Restore.RESTORED) record.set(null);
    return r;
  }

  /**
   * Resume's Private DNS step. Turns the blocker back on only while Private DNS still holds
   * exactly what Suspend restored; a change made by hand during the suspension is left alone.
   * The record is consumed on every path, so it can never turn the blocker on later. Returns the
   * journal note, or null when there was nothing to resume.
   */
  static String resumeBlocker(Settings s, ResumeRecord record, Enabler enabler) throws Exception {
    JSONObject r = record.get();
    if (r == null) return null;
    try {
      if (!liveEquals(s, r)) return "left_changed";
      if (!s.canWrite()) return "needs_permission";
      try {
        enabler.enable(r.getString("host"));
        return "resumed";
      } catch (Exception e) {
        return "failed";
      }
    } finally {
      record.set(null);
    }
  }

  /** The shop is re-sent only while the blocker is live on the server's resolver. */
  static boolean shopLive(JSONObject privacy, Settings s) {
    return shopStays(privacy) && live(s, privacy.optString("blockerHost")) == Live.BLOCKER;
  }

  /** The shop allowance only makes sense while the blocker points at the server's resolver. */
  static boolean shopStays(JSONObject privacy) {
    return privacy.optBoolean("shop")
        && privacy.has("blockerHost")
        && isServerResolver(privacy.optString("blockerHost"), privacy.optString("serverResolverHost"));
  }

  /**
   * Offline Off that also drops a pending resume first: once the owner turned the blocker off,
   * a later Resume must never turn it back on. Local writes only.
   */
  static Restore turnOff(Settings s, Saved b, ResumeRecord record) throws Exception {
    record.set(null);
    return turnOff(s, b);
  }

  /** Offline Off: restores the saved values, or leaves a manual change alone. */
  static Restore turnOff(Settings s, Saved b) throws Exception {
    Restore r = restoreOrManual(s, b.get());
    if (r == Restore.RESTORED || r == Restore.LEFT_CHANGED) b.set(null);
    return r;
  }

  /** The Test button: en-lon must fail to resolve while the server's own host still resolves. */
  static String testResult(boolean booxResolves, boolean serverResolves) {
    if (booxResolves) return "not_blocked";
    return serverResolves ? "blocked" : "no_dns";
  }
}

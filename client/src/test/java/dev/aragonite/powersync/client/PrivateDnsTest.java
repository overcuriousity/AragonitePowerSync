package dev.aragonite.powersync.client;

import static org.junit.Assert.*;

import java.util.*;
import org.json.JSONObject;
import org.junit.Test;

public class PrivateDnsTest {
  static class FakeSettings implements PrivateDns.Settings {
    final Map<String, String> values = new HashMap<>();
    final List<String> log = new ArrayList<>();
    boolean canWrite = true, dropWrites;
    final Set<Integer> failAt = new HashSet<>(); // 1-based put numbers that store and then throw
    final Set<Integer> rejectAt = new HashSet<>(); // 1-based put numbers that throw without storing

    public String get(String key) { return values.get(key); }

    public void put(String key, String value) throws Exception {
      log.add(key.replace("private_dns_", "") + "=" + value);
      if (rejectAt.contains(log.size())) throw new IllegalStateException("put rejected");
      if (!dropWrites) values.put(key, value);
      if (failAt.contains(log.size())) throw new IllegalStateException("put failed");
    }

    public boolean canWrite() { return canWrite; }
  }

  @Test
  public void hostValidation() throws Exception {
    assertEquals("dns.example.org", PrivateDns.host(" DNS.Example.ORG "));
    String[] bad = {"", "localhost", "https://dns.example", "dns.example:853", "a..b",
        "a".repeat(64) + ".example", "-a.example", "dns.example/x", "9.9.9.9", "1.1.1.1", "10.0.0.53"};
    assertEquals("dns9.quad9.net", PrivateDns.host("dns9.quad9.net"));
    for (String b : bad) {
      try {
        PrivateDns.host(b);
        fail("accepted " + b);
      } catch (UserError expected) {
      }
    }
  }

  @Test
  public void enableWritesSpecifierThenMode() throws Exception {
    FakeSettings s = new FakeSettings();
    PrivateDns.enable(s, "dns.example");
    assertEquals(Arrays.asList("specifier=dns.example", "mode=hostname"), s.log);
    assertEquals(PrivateDns.Live.BLOCKER, PrivateDns.live(s, "DNS.example"));
    FakeSettings d = new FakeSettings();
    d.dropWrites = true;
    try {
      PrivateDns.enable(d, "dns.example");
      fail();
    } catch (UserError expected) {
    }
  }

  @Test
  public void restoreExactIncludingNull() throws Exception {
    FakeSettings s = new FakeSettings();
    JSONObject saved = PrivateDns.saved(s, "dns.example");
    PrivateDns.enable(s, "dns.example");
    s.log.clear();
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.restore(s, saved));
    assertNull(s.get(PrivateDns.MODE));
    assertNull(s.get(PrivateDns.SPECIFIER));
    assertEquals(Arrays.asList("mode=null", "specifier=null"), s.log);

    FakeSettings h = new FakeSettings();
    h.values.put(PrivateDns.MODE, "hostname");
    h.values.put(PrivateDns.SPECIFIER, "my.dns");
    JSONObject saved2 = PrivateDns.saved(h, "dns.example");
    PrivateDns.enable(h, "dns.example");
    h.log.clear();
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.restore(h, saved2));
    assertEquals(Arrays.asList("specifier=my.dns", "mode=hostname"), h.log);
    assertEquals("my.dns", h.get(PrivateDns.SPECIFIER));
  }

  @Test
  public void restoreLeavesManualChange() throws Exception {
    FakeSettings s = new FakeSettings();
    JSONObject saved = PrivateDns.saved(s, "a.example");
    PrivateDns.enable(s, "a.example");
    s.values.put(PrivateDns.SPECIFIER, "b.example");
    s.log.clear();
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.restore(s, saved));
    assertTrue(s.log.isEmpty());
    assertEquals("b.example", s.get(PrivateDns.SPECIFIER));
    s.values.put(PrivateDns.MODE, "off");
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.restore(s, saved));
    assertTrue(s.log.isEmpty());
    assertEquals("off", s.get(PrivateDns.MODE));
    assertEquals(PrivateDns.Restore.NOTHING_SAVED, PrivateDns.restore(s, null));
  }

  @Test
  public void restoreWithoutPermission() throws Exception {
    FakeSettings s = new FakeSettings();
    JSONObject saved = PrivateDns.saved(s, "a.example");
    PrivateDns.enable(s, "a.example");
    s.canWrite = false;
    s.log.clear();
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.restore(s, saved));
    assertTrue(s.log.isEmpty());
  }

  @Test
  public void isServerResolver() {
    assertTrue(PrivateDns.isServerResolver("DNS.example", "dns.EXAMPLE"));
    assertFalse(PrivateDns.isServerResolver("", "dns.example"));
    assertFalse(PrivateDns.isServerResolver("dns.example", ""));
    assertFalse(PrivateDns.isServerResolver("a.example", "b.example"));
  }

  /** The saved values in the baseline; every change is logged into the shared settings log. */
  static class FakeSaved implements PrivateDns.Saved {
    JSONObject value;
    final List<String> log;

    FakeSaved(JSONObject initial, List<String> log) { value = initial; this.log = log; }

    public JSONObject get() { return value; }

    public void set(JSONObject v) {
      log.add("baseline=" + (v == null ? "none" : v.optString("host")));
      value = v;
    }
  }

  @Test
  public void restoreThrowsWhenWritesAreDropped() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    JSONObject saved = PrivateDns.saved(s, "a.example");
    PrivateDns.enable(s, "a.example");
    s.dropWrites = true;
    try {
      PrivateDns.restore(s, saved);
      fail();
    } catch (UserError expected) {
    }
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.restoreOrManual(s, saved));
    assertEquals(PrivateDns.Live.BLOCKER, PrivateDns.live(s, "a.example"));
  }

  @Test
  public void turnOnSavesBeforeAnyWrite() throws Exception {
    FakeSettings s = new FakeSettings();
    FakeSaved b = new FakeSaved(null, s.log);
    JSONObject stored = PrivateDns.turnOn(s, b, "a.example");
    assertEquals(Arrays.asList("baseline=a.example", "specifier=a.example", "mode=hostname"), s.log);
    assertTrue(stored.isNull("mode"));
    assertTrue(stored.isNull("specifier"));
    assertSame(b.value, stored);
  }

  @Test
  public void turnOnAgainKeepsTheOriginalValues() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "opportunistic");
    FakeSaved b = new FakeSaved(null, s.log);
    PrivateDns.turnOn(s, b, "a.example");
    PrivateDns.turnOn(s, b, "b.example");
    assertEquals("opportunistic", b.value.getString("mode"));
    assertTrue(b.value.isNull("specifier"));
    assertEquals("b.example", b.value.getString("host"));
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.turnOff(s, b));
    assertEquals("opportunistic", s.get(PrivateDns.MODE));
    assertNull(s.get(PrivateDns.SPECIFIER));
    assertNull(b.value);
  }

  @Test
  public void turnOnFailureBeforeAnyChangeDropsTheSavedValues() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    s.dropWrites = true;
    FakeSaved b = new FakeSaved(null, s.log);
    try {
      PrivateDns.turnOn(s, b, "a.example");
      fail();
    } catch (UserError expected) {
    }
    assertNull(b.value);
    assertEquals("off", s.get(PrivateDns.MODE));
  }

  @Test
  public void turnOnFailureAfterTheWriteRestores() throws Exception {
    FakeSettings r = new FakeSettings();
    r.values.put(PrivateDns.MODE, "off");
    r.failAt.add(2); // the mode write lands, then reports failure
    FakeSaved rb = new FakeSaved(null, new ArrayList<>());
    try {
      PrivateDns.turnOn(r, rb, "a.example");
      fail();
    } catch (IllegalStateException expected) {
    }
    assertNull(rb.value);
    assertEquals("off", r.get(PrivateDns.MODE));
    assertNull(r.get(PrivateDns.SPECIFIER));
  }

  @Test
  public void turnOnFailureWithAFailedRestoreKeepsTheSavedValues() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    s.failAt.addAll(Arrays.asList(2, 3));
    FakeSaved b = new FakeSaved(null, new ArrayList<>());
    try {
      PrivateDns.turnOn(s, b, "a.example");
      fail();
    } catch (IllegalStateException expected) {
    }
    assertEquals("a.example", b.value.getString("host"));
    assertEquals("off", b.value.getString("mode"));
  }

  @Test
  public void repointFailureKeepsTheActiveBlocker() throws Exception {
    FakeSettings s = new FakeSettings();
    FakeSaved b = new FakeSaved(null, s.log);
    PrivateDns.turnOn(s, b, "a.example");
    s.dropWrites = true;
    try {
      PrivateDns.turnOn(s, b, "b.example");
      fail();
    } catch (UserError expected) {
    }
    assertEquals("a.example", b.value.getString("host"));
    assertEquals(PrivateDns.Live.BLOCKER, PrivateDns.live(s, "a.example"));
  }

  @Test
  public void turnOffOutcomes() throws Exception {
    FakeSettings s = new FakeSettings();
    FakeSaved b = new FakeSaved(null, s.log);
    assertEquals(PrivateDns.Restore.NOTHING_SAVED, PrivateDns.turnOff(s, b));

    PrivateDns.turnOn(s, b, "a.example");
    s.canWrite = false;
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.turnOff(s, b));
    assertNotNull(b.value);

    s.canWrite = true;
    s.dropWrites = true;
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.turnOff(s, b));
    assertNotNull(b.value);

    s.dropWrites = false;
    s.values.put(PrivateDns.SPECIFIER, "mine.example");
    s.log.clear();
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.turnOff(s, b));
    assertNull(b.value);
    assertEquals(Arrays.asList("baseline=none"), s.log);
    assertEquals("mine.example", s.get(PrivateDns.SPECIFIER));
  }

  @Test
  public void testResult() {
    assertEquals("blocked", PrivateDns.testResult(false, true));
    assertEquals("no_dns", PrivateDns.testResult(false, false));
    assertEquals("not_blocked", PrivateDns.testResult(true, true));
    assertEquals("not_blocked", PrivateDns.testResult(true, false));
  }

  @Test
  public void turnOnFailureWithARejectedModeRestoresTheSpecifier() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    s.values.put(PrivateDns.SPECIFIER, "mine.example");
    s.rejectAt.add(2); // the specifier write lands, the mode write is refused
    FakeSaved b = new FakeSaved(null, new ArrayList<>());
    try {
      PrivateDns.turnOn(s, b, "a.example");
      fail();
    } catch (IllegalStateException expected) {
    }
    assertNull(b.value);
    assertEquals("off", s.get(PrivateDns.MODE));
    assertEquals("mine.example", s.get(PrivateDns.SPECIFIER));
    assertEquals(Arrays.asList("specifier=a.example", "mode=hostname", "specifier=mine.example"), s.log);
  }

  @Test
  public void repointFailureWithARejectedModePutsTheOldBlockerBack() throws Exception {
    FakeSettings s = new FakeSettings();
    FakeSaved b = new FakeSaved(null, new ArrayList<>());
    PrivateDns.turnOn(s, b, "a.example");
    s.log.clear();
    s.rejectAt.add(2); // the new specifier lands; the (unchanged) mode write is refused
    try {
      PrivateDns.turnOn(s, b, "b.example");
      fail();
    } catch (IllegalStateException expected) {
    }
    assertEquals("a.example", b.value.getString("host"));
    assertTrue(b.value.isNull("mode"));
    assertEquals(PrivateDns.Live.BLOCKER, PrivateDns.live(s, "a.example"));
  }

  /** The privacy file's resume record; every change is logged into the shared settings log. */
  static class FakeRecord implements PrivateDns.ResumeRecord {
    JSONObject value;
    final List<String> log;
    boolean failSet;

    FakeRecord(JSONObject initial, List<String> log) { value = initial; this.log = log; }

    public JSONObject get() { return value; }

    public void set(JSONObject v) {
      log.add("record=" + (v == null ? "none" : v.optString("host")));
      if (failSet) throw new IllegalStateException("record write failed");
      value = v;
    }
  }

  @Test
  public void onlyAnExactRestoreResumesTheBlocker() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "opportunistic");
    JSONObject saved = PrivateDns.saved(s, "a.example");
    PrivateDns.enable(s, "a.example");
    s.log.clear();
    FakeRecord r = new FakeRecord(null, s.log);
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.suspendRestore(s, saved, r));
    // Saved before the restore writes anything.
    assertEquals(Arrays.asList("record=a.example", "mode=opportunistic", "specifier=null"), s.log);
    assertEquals("opportunistic", r.value.getString("mode"));
    assertTrue(r.value.isNull("specifier"));

    FakeSettings m = new FakeSettings();
    JSONObject saved2 = PrivateDns.saved(m, "a.example");
    PrivateDns.enable(m, "a.example");
    m.values.put(PrivateDns.MODE, "off"); // changed by hand before suspending
    FakeRecord r2 = new FakeRecord(null, m.log);
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.suspendRestore(m, saved2, r2));
    assertNull(r2.value);

    FakeSettings n = new FakeSettings();
    JSONObject saved3 = PrivateDns.saved(n, "a.example");
    PrivateDns.enable(n, "a.example");
    n.canWrite = false;
    FakeRecord r3 = new FakeRecord(null, n.log);
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.suspendRestore(n, saved3, r3));
    assertNull(r3.value);
    assertEquals(PrivateDns.Restore.NOTHING_SAVED, PrivateDns.suspendRestore(n, null, r3));
  }

  @Test
  public void aSuspendRetryAfterACrashStillResumes() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    JSONObject saved = PrivateDns.saved(s, "a.example");
    PrivateDns.enable(s, "a.example");
    FakeRecord r = new FakeRecord(null, s.log);
    PrivateDns.suspendRestore(s, saved, r);
    // The app died before the baseline dropped privateDns: the retry finds the restore done.
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.suspendRestore(s, saved, r));
    assertEquals("a.example", r.value.getString("host"));
    // Without the earlier record the same live values count as a manual change.
    FakeRecord fresh = new FakeRecord(null, s.log);
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.suspendRestore(s, saved, fresh));
    assertNull(fresh.value);
    // A record for another host does not count either.
    FakeRecord other = new FakeRecord(new JSONObject(saved.toString()).put("host", "b.example"), s.log);
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.suspendRestore(s, saved, other));
    assertNull(other.value);
  }

  private static JSONObject record(String mode, String specifier) throws Exception {
    return new JSONObject().put("host", "a.example")
        .put("mode", mode == null ? JSONObject.NULL : mode)
        .put("specifier", specifier == null ? JSONObject.NULL : specifier);
  }

  @Test
  public void resumeReenablesOnlyOverTheRestoredValues() throws Exception {
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    List<String> enabled = new ArrayList<>();
    FakeRecord r = new FakeRecord(record("off", null), s.log);
    assertEquals("resumed", PrivateDns.resumeBlocker(s, r, enabled::add));
    assertEquals(Arrays.asList("a.example"), enabled);
    assertNull(r.value);
    assertNull(PrivateDns.resumeBlocker(s, r, enabled::add));
    assertEquals(1, enabled.size());
  }

  @Test
  public void resumeConsumesTheRecordOnEveryPath() throws Exception {
    List<String> enabled = new ArrayList<>();
    // Changed by hand during the suspension: left alone.
    FakeSettings m = new FakeSettings();
    m.values.put(PrivateDns.MODE, "hostname");
    m.values.put(PrivateDns.SPECIFIER, "mine.example");
    FakeRecord r = new FakeRecord(record("off", null), m.log);
    assertEquals("left_changed", PrivateDns.resumeBlocker(m, r, enabled::add));
    assertNull(r.value);
    assertEquals("mine.example", m.get(PrivateDns.SPECIFIER));
    // A record without the restored values (never verified) is never re-enabled.
    FakeSettings o = new FakeSettings();
    FakeRecord legacy = new FakeRecord(new JSONObject().put("host", "a.example"), o.log);
    assertEquals("left_changed", PrivateDns.resumeBlocker(o, legacy, enabled::add));
    assertNull(legacy.value);
    // No permission.
    FakeSettings p = new FakeSettings();
    p.canWrite = false;
    FakeRecord rp = new FakeRecord(record(null, null), p.log);
    assertEquals("needs_permission", PrivateDns.resumeBlocker(p, rp, enabled::add));
    assertNull(rp.value);
    // The enable step fails.
    FakeRecord rf = new FakeRecord(record(null, null), p.log);
    p.canWrite = true;
    assertEquals("failed", PrivateDns.resumeBlocker(p, rf, h -> { throw new IllegalStateException("x"); }));
    assertNull(rf.value);
    assertTrue(enabled.isEmpty());
  }

  @Test
  public void offDropsAPendingResume() throws Exception {
    // A suspend restore that crashed before the baseline write leaves the record and the saved values.
    FakeSettings s = new FakeSettings();
    s.values.put(PrivateDns.MODE, "off");
    FakeSaved b = new FakeSaved(null, s.log);
    PrivateDns.turnOn(s, b, "a.example");
    FakeRecord r = new FakeRecord(null, s.log);
    assertEquals(PrivateDns.Restore.RESTORED, PrivateDns.suspendRestore(s, b.value, r));
    assertNotNull(r.value);
    // The owner presses Off: the record goes, whatever the restore outcome.
    assertEquals(PrivateDns.Restore.LEFT_CHANGED, PrivateDns.turnOff(s, b, r));
    assertNull(r.value);
    assertNull(b.value);
    List<String> enabled = new ArrayList<>();
    assertNull(PrivateDns.resumeBlocker(s, r, enabled::add));
    assertTrue(enabled.isEmpty());
    assertEquals("off", s.get(PrivateDns.MODE));
    // Also without the permission (Off then needs the manual steps).
    FakeSettings n = new FakeSettings();
    FakeSaved nb = new FakeSaved(null, n.log);
    PrivateDns.turnOn(n, nb, "a.example");
    n.canWrite = false;
    FakeRecord nr = new FakeRecord(PrivateDns.saved(n, "a.example"), n.log);
    assertEquals(PrivateDns.Restore.NEEDS_MANUAL, PrivateDns.turnOff(n, nb, nr));
    assertNull(nr.value);
  }

  @Test
  public void shopIsResentOnlyBehindALiveBlocker() throws Exception {
    JSONObject p = new JSONObject().put("shop", true).put("blockerHost", "dns.example").put("serverResolverHost", "dns.example");
    FakeSettings s = new FakeSettings();
    PrivateDns.enable(s, "dns.example");
    assertTrue(PrivateDns.shopLive(p, s));
    s.values.put(PrivateDns.MODE, "off");
    assertFalse(PrivateDns.shopLive(p, s));
    s.values.put(PrivateDns.MODE, "hostname");
    assertFalse(PrivateDns.shopLive(new JSONObject(p.toString()).put("serverResolverHost", "other.example"), s));
  }

  @Test
  public void shopStaysOnlyBehindTheServerResolver() throws Exception {
    JSONObject p = new JSONObject().put("shop", true).put("blockerHost", "dns.example").put("serverResolverHost", "DNS.example");
    assertTrue(PrivateDns.shopStays(p));
    assertFalse(PrivateDns.shopStays(new JSONObject(p.toString()).put("blockerHost", "dns.quad9.net")));
    assertFalse(PrivateDns.shopStays(new JSONObject(p.toString()).put("serverResolverHost", "")));
    JSONObject noBlocker = new JSONObject(p.toString());
    noBlocker.remove("blockerHost");
    assertFalse(PrivateDns.shopStays(noBlocker));
    assertFalse(PrivateDns.shopStays(new JSONObject(p.toString()).put("shop", false)));
  }
}

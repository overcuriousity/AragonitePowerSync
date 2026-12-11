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
        "a".repeat(64) + ".example", "-a.example", "dns.example/x"};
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

  @Test
  public void onlyAnExactRestoreResumesTheBlocker() throws Exception {
    JSONObject saved = new JSONObject().put("mode", JSONObject.NULL).put("specifier", JSONObject.NULL).put("host", "a.example");
    assertEquals("a.example", PrivateDns.resumeHostAfter(PrivateDns.Restore.RESTORED, saved));
    assertNull(PrivateDns.resumeHostAfter(PrivateDns.Restore.LEFT_CHANGED, saved));
    assertNull(PrivateDns.resumeHostAfter(PrivateDns.Restore.NEEDS_MANUAL, saved));
    assertNull(PrivateDns.resumeHostAfter(PrivateDns.Restore.RESTORED, null));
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

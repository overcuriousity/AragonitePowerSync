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

    public String get(String key) { return values.get(key); }

    public void put(String key, String value) {
      log.add(key.replace("private_dns_", "") + "=" + value);
      if (!dropWrites) values.put(key, value);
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
}

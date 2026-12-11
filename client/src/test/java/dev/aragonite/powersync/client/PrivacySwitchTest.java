package dev.aragonite.powersync.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PrivacySwitchTest {
    private final List<String> calls = new ArrayList<>();

    private PrivacySwitch.Server server(Exception failOn, boolean failRevert) {
        return body -> {
            boolean value = body.getBoolean("firmware");
            calls.add("server firmware=" + value);
            if (failOn != null && calls.size() == 1) throw failOn;
            if (failRevert && calls.size() > 1) throw new IllegalStateException("revert");
        };
    }

    private PrivacySwitch.Device device(Exception failure) {
        return allowed -> {
            calls.add("device " + allowed);
            if (failure != null) throw failure;
        };
    }

    @Test
    public void serverFirstThenDevice() throws Exception {
        PrivacySwitch.setFirmware(true, server(null, false), device(null));
        assertEquals(List.of("server firmware=true", "device true"), calls);
    }

    @Test
    public void serverFailureLeavesDeviceUntouched() {
        Exception failure = new Exception("server");
        try {
            PrivacySwitch.setFirmware(true, server(failure, false), device(null));
            fail("expected the server failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true"), calls);
    }

    @Test
    public void deviceFailureRevertsServer() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(true, server(null, false), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true", "device true", "server firmware=false"), calls);
    }

    @Test
    public void revertFailureStillThrowsDeviceError() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(true, server(null, true), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true", "device true", "server firmware=false"), calls);
    }

    private PrivacySwitch.Store store(boolean initial) {
        boolean[] value = {initial};
        return new PrivacySwitch.Store() {
            public boolean get() { calls.add("get " + value[0]); return value[0]; }
            public void set(boolean allowed) { value[0] = allowed; calls.add("save " + allowed); }
        };
    }

    @Test
    public void choiceIsSavedAfterServerAndBeforeDevice() throws Exception {
        PrivacySwitch.setFirmware(true, server(null, false), store(false), device(null));
        assertEquals(List.of("server firmware=true", "get false", "save true", "device true"), calls);
    }

    @Test
    public void serverFailureLeavesSavedChoiceUntouched() {
        Exception failure = new Exception("server");
        try {
            PrivacySwitch.setFirmware(true, server(failure, false), store(false), device(null));
            fail("expected the server failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true"), calls);
    }

    @Test
    public void deviceFailureRestoresSavedChoiceThenServer() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(false, server(null, false), store(true), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=false", "get true", "save false", "device false", "save true", "server firmware=true"), calls);
    }

    @Test
    public void deviceFailureRevertsServerToTheStoredValue() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(true, server(null, false), store(true), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true", "get true", "save true", "device true", "save true", "server firmware=true"), calls);
    }

    @Test
    public void storeFailureRevertsServerWithoutTouchingTheDevice() {
        Exception failure = new Exception("store");
        PrivacySwitch.Store broken = new PrivacySwitch.Store() {
            public boolean get() { calls.add("get false"); return false; }
            public void set(boolean allowed) throws Exception { calls.add("save " + allowed); throw failure; }
        };
        try {
            PrivacySwitch.setFirmware(true, server(null, false), broken, device(null));
            fail("expected the store failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("server firmware=true", "get false", "save true", "server firmware=false"), calls);
    }

    @Test
    public void accessMissingOnTheServerSaysToUpdateIt() {
        assertEquals(R.string.error_server_lacks_privacy_switches,
            PrivacySwitch.accessError(new UserError(R.string.error_server_http_status, 404)).message);
        assertEquals(R.string.error_server_lacks_privacy_switches,
            PrivacySwitch.accessError(new UserError(R.string.error_server_http_status, 405)).message);
        assertEquals(R.string.error_server_lacks_privacy_switches,
            PrivacySwitch.accessError(new UserError(R.string.error_server_http_status, 501)).message);
        UserError other = new UserError(R.string.error_server_http_status, 500);
        assertSame(other, PrivacySwitch.accessError(other));
        UserError conflict = new UserError(R.string.error_this_server_is_linked_to_a_different);
        assertSame(conflict, PrivacySwitch.accessError(conflict));
    }
}

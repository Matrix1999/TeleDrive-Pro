import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;

/** Exercises the real optimized app's SFTP code, not a separate debug client. */
public final class SftpAndroidSmoke {
    private static final String CORE = "com.drdisagree.teledrive.core.remote.";
    private static final byte[] PAYLOAD =
            "TeleDrive Android runtime smoke fixture\n".getBytes(StandardCharsets.UTF_8);

    private static Object workspace(int port, String pin, String password) throws Exception {
        Class<?> profile = Class.forName(CORE + "WorkspaceProfile");
        Object settings = profile.getConstructor(String.class, String.class, String.class,
                int.class, String.class, String.class, String.class, String.class,
                String.class, java.util.List.class).newInstance(UUID.randomUUID().toString(),
                "Isolated CI fixture", "127.0.0.1", port, "fixture", pin, password,
                "", "", Collections.emptyList());
        return Class.forName(CORE + "SftpWorkspace").getConstructor(profile).newInstance(settings);
    }

    private static void require(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }

    private static void reject(int port, String pin, String password, String reason) throws Exception {
        Object client = workspace(port, pin, password);
        try {
            client.getClass().getMethod("home").invoke(client);
            throw new AssertionError("Unexpected acceptance: " + reason);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            String message = cause == null ? "" : String.valueOf(cause.getMessage());
            require(message.toLowerCase(java.util.Locale.ROOT).contains(reason),
                    "Unexpected rejection: " + message);
        }
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        String pin = args[1], password = args[2];
        Object client = workspace(port, pin, password);
        require("/".equals(client.getClass().getMethod("home").invoke(client)),
                "Home lookup failed");
        java.util.List<?> listing = (java.util.List<?>) client.getClass()
                .getMethod("list", String.class).invoke(client, "/");
        require(listing.size() == 1, "Unexpected directory listing");
        Class<?> monitor = Class.forName("com.jcraft.jsch.SftpProgressMonitor");
        Object progress = Proxy.newProxyInstance(monitor.getClassLoader(), new Class<?>[]{monitor},
                (proxy, method, arguments) -> method.getReturnType() == boolean.class ? Boolean.TRUE : null);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        client.getClass().getMethod("download", String.class, OutputStream.class, monitor)
                .invoke(client, "/sample.txt", output, progress);
        require(java.util.Arrays.equals(output.toByteArray(), PAYLOAD), "Download bytes differ");
        reject(port, "SHA256:" + "A".repeat(43), password, "fingerprint mismatch");
        reject(port, pin, "wrong-" + password, "authentication failed");
        System.out.println("SFTP_ANDROID_SMOKE_PASS");
    }
}

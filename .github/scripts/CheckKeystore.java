import java.io.File;
import java.security.Key;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.HexFormat;

/**
 * Проверяет keystore и пароли до сборки. Печатает только код результата:
 * значения секретов и тексты исключений наружу не выходят.
 */
public class CheckKeystore {
    public static void main(String[] args) {
        String result;
        try {
            result = check(new File(args[0]), args[1]);
        } catch (Throwable t) {
            result = "UNKNOWN";
        }
        System.out.println(result);
        System.exit(result.equals("OK") ? 0 : 1);
    }

    private static String check(File file, String expected) throws Exception {
        char[] storePass = System.getenv("KEYSTORE_PASSWORD").toCharArray();
        char[] keyPass = System.getenv("KEY_PASSWORD").toCharArray();
        String alias = System.getenv("KEY_ALIAS");

        KeyStore store;
        try {
            store = KeyStore.getInstance(file, storePass);
        } catch (Exception e) {
            return causedBy(e, java.security.UnrecoverableKeyException.class)
                    ? "BAD_STORE_PASSWORD" : "BAD_KEYSTORE";
        }

        if (!store.containsAlias(alias)) return "BAD_ALIAS";
        if (!store.isKeyEntry(alias)) return "NOT_A_KEY";

        Key key;
        try {
            key = store.getKey(alias, keyPass);
        } catch (Exception e) {
            return "BAD_KEY_PASSWORD";
        }
        if (!(key instanceof PrivateKey)) return "NOT_A_KEY";

        Certificate cert = store.getCertificate(alias);
        if (cert == null) return "NOT_A_KEY";
        String digest = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        return digest.equalsIgnoreCase(expected) ? "OK" : "BAD_CERT";
    }

    private static boolean causedBy(Throwable t, Class<?> type) {
        for (; t != null; t = t.getCause()) {
            if (type.isInstance(t)) return true;
        }
        return false;
    }
}

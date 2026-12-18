package indi.etern.musichud.server.api.impl.ncm.direct;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

// Process-wide state mirroring module-level globals in api-enhanced util/request.js.
public final class NcmSession {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String WNMCID = generateWnmcid();
    private static final List<IpRange> CN_IP_RANGES = loadCnIpRanges();
    private static final long CN_IP_TOTAL = CN_IP_RANGES.stream().mapToLong(IpRange::count).sum();

    public static volatile String deviceId;
    public static volatile String anonymousToken;
    public static volatile String capturedNmtid;
    public static volatile NcmCrypto.XeapiKeyState xeapiKeyState;
    public static volatile String xeapiSessionId = "";
    public static volatile byte[] xeapiSessionKey;
    public static final AtomicInteger nmtidRetriesLeft = new AtomicInteger(3);
    public static final Object anonymousLock = new Object();
    public static final Object xeapiKeyLock = new Object();
    private static volatile String cnIp;

    private NcmSession() {
    }

    private static String generateWnmcid() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            builder.append((char) ('a' + RANDOM.nextInt(26)));
        }
        return builder + "." + System.currentTimeMillis() + ".01.0";
    }

    public static String wnmcid() {
        return WNMCID;
    }

    public static String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        RANDOM.nextBytes(data);
        StringBuilder builder = new StringBuilder(bytes * 2);
        for (byte b : data) {
            builder.append(Character.forDigit((b >> 4) & 0xF, 16));
            builder.append(Character.forDigit(b & 0xF, 16));
        }
        return builder.toString();
    }

    public static byte[] randomBytes(int length) {
        byte[] data = new byte[length];
        RANDOM.nextBytes(data);
        return data;
    }

    public static String generateDeviceId() {
        String hex = "0123456789ABCDEF";
        StringBuilder builder = new StringBuilder(52);
        for (int i = 0; i < 52; i++) {
            builder.append(hex.charAt(RANDOM.nextInt(hex.length())));
        }
        deviceId = builder.toString();
        return deviceId;
    }

    public static String ensureDeviceId() {
        String current = deviceId;
        return current != null ? current : generateDeviceId();
    }

    public static String cnIp() {
        String current = cnIp;
        if (current == null) {
            synchronized (NcmSession.class) {
                if (cnIp == null) {
                    cnIp = randomCnIp();
                }
                current = cnIp;
            }
        }
        return current;
    }

    public static int randomInt(int bound) {
        return RANDOM.nextInt(bound);
    }

    private static String randomCnIp() {
        if (CN_IP_RANGES.isEmpty() || CN_IP_TOTAL <= 0) {
            return fallbackCnIp();
        }
        long offset = (long) (RANDOM.nextDouble() * CN_IP_TOTAL);
        for (IpRange range : CN_IP_RANGES) {
            long count = range.count();
            if (offset < count) {
                return ipv4ToString(range.start() + (long) (RANDOM.nextDouble() * count));
            }
            offset -= count;
        }
        return fallbackCnIp();
    }

    // Fallback from api-enhanced util/index.js when the bundled range list is unavailable.
    private static String fallbackCnIp() {
        return "116." + (25 + RANDOM.nextInt(70)) + "."
                + (1 + RANDOM.nextInt(255)) + "." + (1 + RANDOM.nextInt(255));
    }

    private static List<IpRange> loadCnIpRanges() {
        List<IpRange> ranges = new ArrayList<>();
        try (InputStream input = NcmSession.class.getClassLoader().getResourceAsStream("china_ip_ranges.txt")) {
            if (input == null) {
                return List.of();
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int slash = line.indexOf('/');
                if (slash <= 0) {
                    continue;
                }
                try {
                    long ip = ipv4ToLong(line.substring(0, slash));
                    int prefix = Integer.parseInt(line.substring(slash + 1));
                    long mask = prefix == 0 ? 0L : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
                    long start = ip & mask;
                    long end = start | (~mask & 0xffffffffL);
                    ranges.add(new IpRange(start, end));
                } catch (RuntimeException ignored) {
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
        ranges.sort(Comparator.comparingLong(IpRange::count).reversed());
        return List.copyOf(ranges);
    }

    private static long ipv4ToLong(String text) {
        String[] parts = text.split("\\.");
        if (parts.length != 4) {
            throw new IllegalArgumentException(text);
        }
        long value = 0;
        for (String part : parts) {
            int octet = Integer.parseInt(part);
            if (octet < 0 || octet > 255) {
                throw new IllegalArgumentException(text);
            }
            value = (value << 8) | octet;
        }
        return value;
    }

    private static String ipv4ToString(long value) {
        return ((value >>> 24) & 0xff) + "." + ((value >>> 16) & 0xff) + "."
                + ((value >>> 8) & 0xff) + "." + (value & 0xff);
    }

    private record IpRange(long start, long end) {
        long count() {
            return end - start + 1;
        }
    }
}

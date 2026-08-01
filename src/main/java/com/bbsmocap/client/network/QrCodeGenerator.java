package com.bbsmocap.client.network;

import java.nio.charset.StandardCharsets;

/**
 * Pure-Java QR Code generator (Byte mode, Error Correction Level L, auto-version 1..6)
 * so users can scan the local LAN HTTPS URL directly with their smartphone camera.
 */
public final class QrCodeGenerator {

    // Capacities in bytes (Byte mode, EC Level L) for versions 1..6
    private static final int[] MAX_BYTES_L = {0, 17, 32, 53, 78, 106, 134};
    private static final int[] TOTAL_CODEWORDS = {0, 26, 44, 70, 100, 134, 172};
    private static final int[] EC_CODEWORDS_L = {0, 7, 10, 15, 20, 26, 36}; // single-block EC counts for v1..5, v6=2x18
    private static final int[] DATA_CODEWORDS_L = {0, 19, 34, 55, 80, 108, 136};

    private QrCodeGenerator() {}

    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int version = 1;
        while (version <= 5 && data.length > MAX_BYTES_L[version]) {
            version++;
        }
        if (data.length > MAX_BYTES_L[version]) {
            // Truncate safely if URL is unexpectedly huge
            byte[] trimmed = new byte[MAX_BYTES_L[5]];
            System.arraycopy(data, 0, trimmed, 0, trimmed.length);
            data = trimmed;
            version = 5;
        }

        int size = 17 + version * 4;
        int totalDataCw = DATA_CODEWORDS_L[version];
        int ecCw = EC_CODEWORDS_L[version];

        // 1. Build bit stream: mode=0100 (byte), count (8 bits), data, terminator, pad bytes
        byte[] dataCodewords = buildDataCodewords(data, totalDataCw);
        byte[] eccCodewords = computeReedSolomon(dataCodewords, ecCw);

        byte[] allCodewords = new byte[TOTAL_CODEWORDS[version]];
        System.arraycopy(dataCodewords, 0, allCodewords, 0, dataCodewords.length);
        System.arraycopy(eccCodewords, 0, allCodewords, dataCodewords.length, eccCodewords.length);

        // 2. Setup function modules and draw data + best mask (0..7)
        boolean[][] isFunction = new boolean[size][size];
        boolean[][] base = new boolean[size][size];
        drawFunctionPatterns(base, isFunction, version, size);
        drawCodewords(base, isFunction, allCodewords, size);

        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestGrid = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyGrid(base, size);
            applyMask(candidate, isFunction, mask, size);
            drawFormatBits(candidate, mask, size);
            int penalty = computePenalty(candidate, size);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestGrid = candidate;
            }
        }
        return bestGrid != null ? bestGrid : base;
    }

    private static byte[] buildDataCodewords(byte[] data, int targetCodewords) {
        int totalBits = targetCodewords * 8;
        int[] bits = new int[totalBits];
        int ptr = 0;

        ptr = appendBits(bits, ptr, 0b0100, 4); // Byte mode
        ptr = appendBits(bits, ptr, data.length, 8);
        for (byte b : data) {
            ptr = appendBits(bits, ptr, b & 0xFF, 8);
        }

        int term = Math.min(4, totalBits - ptr);
        ptr = appendBits(bits, ptr, 0, term);
        while (ptr % 8 != 0 && ptr < totalBits) {
            bits[ptr++] = 0;
        }

        byte[] out = new byte[targetCodewords];
        int cwIdx = 0;
        for (int i = 0; i < ptr; i += 8) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | bits[i + b];
            }
            out[cwIdx++] = (byte) val;
        }

        boolean alt = false;
        while (cwIdx < targetCodewords) {
            out[cwIdx++] = (byte) (alt ? 0x11 : 0xEC);
            alt = !alt;
        }
        return out;
    }

    private static int appendBits(int[] bits, int ptr, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            bits[ptr++] = (val >>> i) & 1;
        }
        return ptr;
    }

    private static byte[] computeReedSolomon(byte[] data, int degree) {
        int[] div = new int[degree];
        div[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                div[j] = gfMul(div[j], root);
                if (j + 1 < degree) {
                    div[j] ^= div[j + 1];
                }
            }
            root = gfMul(root, 0x02);
        }

        int[] rem = new int[degree];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, degree - 1);
            rem[degree - 1] = 0;
            for (int i = 0; i < degree; i++) {
                rem[i] ^= gfMul(div[i], factor);
            }
        }

        byte[] out = new byte[degree];
        for (int i = 0; i < degree; i++) {
            out[i] = (byte) rem[i];
        }
        return out;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static void drawFunctionPatterns(boolean[][] grid, boolean[][] fn, int version, int size) {
        // Timing patterns
        for (int i = 0; i < size; i++) {
            setFn(grid, fn, 6, i, i % 2 == 0);
            setFn(grid, fn, i, 6, i % 2 == 0);
        }

        // Finder patterns
        drawFinder(grid, fn, 3, 3, size);
        drawFinder(grid, fn, size - 4, 3, size);
        drawFinder(grid, fn, 3, size - 4, size);

        // Alignment pattern (version >= 2 has one at [size - 7, size - 7])
        if (version >= 2) {
            int c = size - 7;
            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    boolean dark = Math.max(Math.abs(dx), Math.abs(dy)) != 1;
                    setFn(grid, fn, c + dx, c + dy, dark);
                }
            }
        }

        // Format info placeholders + dark module
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                fn[8][i] = true;
                fn[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
        setFn(grid, fn, 8, size - 8, true);
    }

    private static void drawFinder(boolean[][] grid, boolean[][] fn, int cx, int cy, int size) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    boolean dark = dist != 2 && dist != 4;
                    setFn(grid, fn, x, y, dark);
                }
            }
        }
    }

    private static void setFn(boolean[][] grid, boolean[][] fn, int x, int y, boolean val) {
        grid[y][x] = val;
        fn[y][x] = true;
    }

    private static void drawCodewords(boolean[][] grid, boolean[][] fn, byte[] data, int size) {
        int i = 0;
        int totalBits = data.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < totalBits) {
                        boolean bit = ((data[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                        grid[y][x] = bit;
                        i++;
                    }
                }
            }
        }
    }

    private static void applyMask(boolean[][] grid, boolean[][] fn, int mask, int size) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (fn[y][x]) {
                    continue;
                }
                boolean invert = switch (mask) {
                    case 0 -> (x + y) % 2 == 0;
                    case 1 -> y % 2 == 0;
                    case 2 -> x % 3 == 0;
                    case 3 -> (x + y) % 3 == 0;
                    case 4 -> (x / 3 + y / 2) % 2 == 0;
                    case 5 -> (x * y) % 2 + (x * y) % 3 == 0;
                    case 6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0;
                    case 7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0;
                    default -> false;
                };
                if (invert) {
                    grid[y][x] = !grid[y][x];
                }
            }
        }
    }

    private static void drawFormatBits(boolean[][] grid, int mask, int size) {
        // EC Level L = 01
        int data = (0b01 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) {
            grid[i][8] = getBit(bits, i);
        }
        grid[7][8] = getBit(bits, 6);
        grid[8][8] = getBit(bits, 7);
        grid[8][7] = getBit(bits, 8);
        for (int i = 9; i < 15; i++) {
            grid[8][14 - i] = getBit(bits, i);
        }

        for (int i = 0; i < 8; i++) {
            grid[8][size - 1 - i] = getBit(bits, i);
        }
        for (int i = 8; i < 15; i++) {
            grid[size - 15 + i][8] = getBit(bits, i);
        }
        grid[size - 8][8] = true;
    }

    private static boolean getBit(int v, int idx) {
        return ((v >>> idx) & 1) != 0;
    }

    private static int computePenalty(boolean[][] grid, int size) {
        int penalty = 0;
        for (int y = 0; y < size; y++) {
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (grid[y][x] == grid[y][x - 1]) {
                    run++;
                    if (run == 5) {
                        penalty += 3;
                    } else if (run > 5) {
                        penalty++;
                    }
                } else {
                    run = 1;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (grid[y][x] == grid[y - 1][x]) {
                    run++;
                    if (run == 5) {
                        penalty += 3;
                    } else if (run > 5) {
                        penalty++;
                    }
                } else {
                    run = 1;
                }
            }
        }
        return penalty;
    }

    private static boolean[][] copyGrid(boolean[][] src, int size) {
        boolean[][] out = new boolean[size][size];
        for (int y = 0; y < size; y++) {
            System.arraycopy(src[y], 0, out[y], 0, size);
        }
        return out;
    }
}

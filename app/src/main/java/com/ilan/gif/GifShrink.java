package com.ilan.gif;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Makes an animated GIF small enough for an MMS while keeping the animation:
 * decodes every frame, then re-encodes with a smaller size, fewer frames and fewer colours
 * until the file fits. Pure Java (no Android classes), so it can be tested on a computer.
 */
public final class GifShrink {
    private GifShrink() {}

    /** Decoded animation: full-canvas ARGB frames and their delays (ms). */
    public static final class Anim {
        public int width, height;
        public final List<int[]> frames = new ArrayList<>();
        public final List<Integer> delays = new ArrayList<>();
    }

    /** Returns a GIF of at most targetBytes, or null if it cannot be made that small (or is not a GIF). */
    public static byte[] shrink(byte[] gif, int targetBytes) {
        Anim a;
        try { a = decode(gif); } catch (Exception e) { return null; }
        if (a == null || a.frames.isEmpty()) return null;
        if (gif.length <= targetBytes) return gif;
        double[] scales = {1.0, 0.85, 0.72, 0.6, 0.5, 0.42, 0.35, 0.3, 0.25};
        int[][] steps = {{1, 256}, {1, 128}, {1, 64}, {2, 128}, {2, 64}, {3, 64}};
        // start near the likely answer: the scale whose area matches the size ratio
        double guess = Math.sqrt((double) targetBytes / gif.length);
        int start = 0;
        while (start < scales.length - 1 && scales[start + 1] >= guess * 1.15) start++;
        for (int si = start; si < scales.length; si++) {
            int w = Math.max(16, (int) Math.round(a.width * scales[si]));
            int h = Math.max(16, (int) Math.round(a.height * scales[si]));
            Anim scaled = scale(a, w, h);
            for (int[] st : steps) {
                Anim use = st[0] > 1 ? dropFrames(scaled, st[0]) : scaled;
                byte[] out = encode(use, st[1]);
                if (out.length <= targetBytes) return out;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- decoding

    public static Anim decode(byte[] d) {
        if (d.length < 13 || d[0] != 'G' || d[1] != 'I' || d[2] != 'F') return null;
        int[] p = {6};
        Anim a = new Anim();
        a.width = u16(d, p); a.height = u16(d, p);
        int flags = d[p[0]++] & 0xff; int bgIndex = d[p[0]++] & 0xff; p[0]++;
        int[] gct = null;
        if ((flags & 0x80) != 0) gct = readTable(d, p, 2 << (flags & 7));
        int W = a.width, H = a.height;
        if (W <= 0 || H <= 0 || (long) W * H > 4_000_000L) return null;
        int[] canvas = new int[W * H];
        int delay = 100, disposal = 0, trans = -1;
        // memory guard: keep at most ~16M pixels of frames; when over, keep every 2nd frame (delays merged)
        int maxFrames = (int) Math.max(4, 16_000_000L / ((long) W * H));
        int step = 1, seen = 0;
        while (p[0] < d.length) {
            int b = d[p[0]++] & 0xff;
            if (b == 0x3B) break;
            if (b == 0x21) {
                int label = d[p[0]++] & 0xff;
                if (label == 0xF9) {
                    int len = d[p[0]++] & 0xff; int start = p[0];
                    int pf = d[start] & 0xff;
                    disposal = (pf >> 2) & 7;
                    delay = ((d[start + 1] & 0xff) | (d[start + 2] & 0xff) << 8) * 10;
                    trans = (pf & 1) != 0 ? d[start + 3] & 0xff : -1;
                    p[0] = start + len;
                    skipBlocks(d, p);
                } else skipBlocks(d, p);
            } else if (b == 0x2C) {
                int ix = u16(d, p), iy = u16(d, p), iw = u16(d, p), ih = u16(d, p);
                int f = d[p[0]++] & 0xff;
                int[] ct = (f & 0x80) != 0 ? readTable(d, p, 2 << (f & 7)) : gct;
                boolean interlace = (f & 0x40) != 0;
                int minCode = d[p[0]++] & 0xff;
                byte[] lzw = readBlocks(d, p);
                if (ct == null || iw <= 0 || ih <= 0) continue;
                byte[] idx = lzwDecode(lzw, minCode, iw * ih);
                int[] before = disposal == 3 ? canvas.clone() : null;
                for (int row = 0; row < ih; row++) {
                    int y = iy + (interlace ? interlacedRow(row, ih) : row);
                    if (y < 0 || y >= H) continue;
                    for (int col = 0; col < iw; col++) {
                        int x = ix + col; if (x < 0 || x >= W) continue;
                        int ci = idx[row * iw + col] & 0xff;
                        if (ci == trans || ci >= ct.length) continue;
                        canvas[y * W + x] = ct[ci];
                    }
                }
                int dl = delay < 20 ? 100 : delay;
                if (seen++ % step == 0) { a.frames.add(canvas.clone()); a.delays.add(dl); }
                else a.delays.set(a.delays.size() - 1, a.delays.get(a.delays.size() - 1) + dl);
                if (a.frames.size() > maxFrames) {
                    Anim half = dropFrames(a, 2); a.frames.clear(); a.frames.addAll(half.frames);
                    a.delays.clear(); a.delays.addAll(half.delays); step *= 2;
                }
                if (disposal == 2) {
                    for (int y = Math.max(0, iy); y < Math.min(H, iy + ih); y++)
                        Arrays.fill(canvas, y * W + Math.max(0, ix), y * W + Math.min(W, ix + iw), 0);
                } else if (disposal == 3 && before != null) canvas = before;
                delay = 100; disposal = 0; trans = -1;
            } else break;
        }
        return a;
    }

    private static int interlacedRow(int row, int h) {
        int[] start = {0, 4, 2, 1}, step = {8, 8, 4, 2};
        int r = row;
        for (int pass = 0; pass < 4; pass++) {
            int n = (h - start[pass] + step[pass] - 1) / step[pass];
            if (n < 0) n = 0;
            if (r < n) return start[pass] + r * step[pass];
            r -= n;
        }
        return row;
    }

    private static byte[] lzwDecode(byte[] data, int minCode, int pixels) {
        byte[] out = new byte[pixels];
        int clear = 1 << minCode, eoi = clear + 1;
        int[] prefix = new int[4096]; byte[] suffix = new byte[4096]; byte[] stack = new byte[4097];
        for (int i = 0; i < clear; i++) suffix[i] = (byte) i;
        int codeSize = minCode + 1, mask = (1 << codeSize) - 1, avail = clear + 2, old = -1;
        int bits = 0, datum = 0, pi = 0; byte first = 0;
        for (byte bt : data) {
            datum |= (bt & 0xff) << bits; bits += 8;
            while (bits >= codeSize) {
                int code = datum & mask; datum >>>= codeSize; bits -= codeSize;
                if (code == clear) { codeSize = minCode + 1; mask = (1 << codeSize) - 1; avail = clear + 2; old = -1; continue; }
                if (code == eoi) return out;
                if (old == -1) { if (pi < pixels) out[pi++] = suffix[code]; old = code; first = suffix[code]; continue; }
                int in = code, sp = 0;
                if (code >= avail) { stack[sp++] = first; code = old; }
                while (code >= clear) { if (sp >= 4096) return out; stack[sp++] = suffix[code]; code = prefix[code]; }
                first = suffix[code]; stack[sp++] = first;
                if (avail < 4096) { prefix[avail] = old; suffix[avail] = first; avail++;
                    if ((avail & mask) == 0 && avail < 4096) { codeSize++; mask = (1 << codeSize) - 1; } }
                old = in;
                while (sp > 0 && pi < pixels) out[pi++] = stack[--sp];
            }
        }
        return out;
    }

    private static int u16(byte[] d, int[] p) { int v = (d[p[0]] & 0xff) | (d[p[0] + 1] & 0xff) << 8; p[0] += 2; return v; }

    private static int[] readTable(byte[] d, int[] p, int n) {
        int[] t = new int[n];
        for (int i = 0; i < n; i++, p[0] += 3)
            t[i] = 0xff000000 | (d[p[0]] & 0xff) << 16 | (d[p[0] + 1] & 0xff) << 8 | (d[p[0] + 2] & 0xff);
        return t;
    }

    private static void skipBlocks(byte[] d, int[] p) {
        while (p[0] < d.length) { int n = d[p[0]++] & 0xff; if (n == 0) break; p[0] += n; }
    }

    private static byte[] readBlocks(byte[] d, int[] p) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        while (p[0] < d.length) { int n = d[p[0]++] & 0xff; if (n == 0) break; o.write(d, p[0], Math.min(n, d.length - p[0])); p[0] += n; }
        return o.toByteArray();
    }

    // ---------------------------------------------------------------- transforms

    static Anim dropFrames(Anim a, int every) {
        Anim r = new Anim(); r.width = a.width; r.height = a.height;
        for (int i = 0; i < a.frames.size(); i += every) {
            int sum = 0;
            for (int j = i; j < Math.min(i + every, a.frames.size()); j++) sum += a.delays.get(j);
            r.frames.add(a.frames.get(i)); r.delays.add(sum);
        }
        return r;
    }

    /** Area-average downscale (smooth, no jagged edges). Transparent pixels become white. */
    static Anim scale(Anim a, int w, int h) {
        if (w == a.width && h == a.height) return a;
        Anim r = new Anim(); r.width = w; r.height = h;
        int W = a.width, H = a.height;
        int[] x0 = new int[w], x1 = new int[w], y0 = new int[h], y1 = new int[h];
        for (int x = 0; x < w; x++) { x0[x] = x * W / w; x1[x] = Math.max(x0[x] + 1, (x + 1) * W / w); }
        for (int y = 0; y < h; y++) { y0[y] = y * H / h; y1[y] = Math.max(y0[y] + 1, (y + 1) * H / h); }
        for (int fi = 0; fi < a.frames.size(); fi++) {
            int[] src = a.frames.get(fi), dst = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                long rs = 0, gs = 0, bs = 0; int n = 0;
                for (int yy = y0[y]; yy < y1[y]; yy++) for (int xx = x0[x]; xx < x1[x]; xx++) {
                    int c = src[yy * W + xx]; if ((c >>> 24) == 0) c = 0xffffffff;
                    rs += (c >> 16) & 0xff; gs += (c >> 8) & 0xff; bs += c & 0xff; n++;
                }
                dst[y * w + x] = 0xff000000 | (int) (rs / n) << 16 | (int) (gs / n) << 8 | (int) (bs / n);
            }
            r.frames.add(dst); r.delays.add(a.delays.get(fi));
        }
        return r;
    }

    // ---------------------------------------------------------------- encoding

    public static byte[] encode(Anim a, int maxColors) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write('G'); o.write('I'); o.write('F'); o.write('8'); o.write('9'); o.write('a');
        w16(o, a.width); w16(o, a.height);
        o.write(0x00); o.write(0); o.write(0); // no global colour table
        // loop forever
        o.write(0x21); o.write(0xFF); o.write(11);
        for (char c : "NETSCAPE2.0".toCharArray()) o.write(c);
        o.write(3); o.write(1); w16(o, 0); o.write(0);
        for (int fi = 0; fi < a.frames.size(); fi++) {
            int[] px = a.frames.get(fi);
            int[] pal = palette(px, maxColors);
            int bitsPal = 1; while ((1 << bitsPal) < pal.length) bitsPal++;
            int size = 1 << bitsPal;
            byte[] idx = mapPixels(px, pal);
            // graphic control: delay, no transparency, disposal "leave in place"
            o.write(0x21); o.write(0xF9); o.write(4); o.write(0x04);
            w16(o, Math.max(2, Math.round(a.delays.get(fi) / 10f))); o.write(0); o.write(0);
            o.write(0x2C); w16(o, 0); w16(o, 0); w16(o, a.width); w16(o, a.height);
            o.write(0x80 | (bitsPal - 1));
            for (int i = 0; i < size; i++) {
                int c = i < pal.length ? pal[i] : 0;
                o.write((c >> 16) & 0xff); o.write((c >> 8) & 0xff); o.write(c & 0xff);
            }
            int minCode = Math.max(2, bitsPal);
            o.write(minCode);
            lzwEncode(idx, minCode, o);
        }
        o.write(0x3B);
        return o.toByteArray();
    }

    private static void w16(ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); }

    /** Popularity palette on a 5-6-5 histogram, with near-duplicate colours merged. */
    private static int[] palette(int[] px, int maxColors) {
        int[] hist = new int[65536];
        for (int c : px) hist[key(c)]++;
        Integer[] keys = new Integer[65536]; int n = 0;
        for (int k = 0; k < 65536; k++) if (hist[k] > 0) keys[n++] = k;
        Integer[] used = Arrays.copyOf(keys, n);
        Arrays.sort(used, (x, y) -> hist[y] - hist[x]);
        int[] pal = new int[Math.min(maxColors, n)]; int cnt = 0;
        int minDist = maxColors >= 256 ? 48 : maxColors >= 128 ? 160 : 400;
        for (int pass = 0; pass < 2 && cnt < pal.length; pass++) {
            for (Integer k : used) {
                if (cnt >= pal.length) break;
                int c = fromKey(k);
                boolean near = false;
                for (int i = 0; i < cnt; i++) {
                    if (pass == 0 ? dist(pal[i], c) < minDist : pal[i] == c) { near = true; break; }
                }
                if (!near) pal[cnt++] = c;
            }
        }
        return Arrays.copyOf(pal, Math.max(2, cnt));
    }

    private static int key(int c) { return ((c >> 19) & 0x1f) << 11 | ((c >> 10) & 0x3f) << 5 | ((c >> 3) & 0x1f); }
    private static int fromKey(int k) { return ((k >> 11) << 3 | 4) << 16 | (((k >> 5) & 0x3f) << 2 | 2) << 8 | ((k & 0x1f) << 3 | 4); }

    private static int dist(int a, int b) {
        int dr = ((a >> 16) & 0xff) - ((b >> 16) & 0xff), dg = ((a >> 8) & 0xff) - ((b >> 8) & 0xff), db = (a & 0xff) - (b & 0xff);
        return 2 * dr * dr + 4 * dg * dg + 3 * db * db;
    }

    private static byte[] mapPixels(int[] px, int[] pal) {
        short[] cache = new short[65536]; Arrays.fill(cache, (short) -1);
        byte[] out = new byte[px.length];
        for (int i = 0; i < px.length; i++) {
            int k = key(px[i]); int v = cache[k];
            if (v < 0) {
                int c = fromKey(k), best = 0, bd = Integer.MAX_VALUE;
                for (int j = 0; j < pal.length; j++) { int dd = dist(pal[j], c); if (dd < bd) { bd = dd; best = j; } }
                cache[k] = (short) best; v = best;
            }
            out[i] = (byte) v;
        }
        return out;
    }

    private static void lzwEncode(byte[] idx, int minCode, ByteArrayOutputStream o) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int clear = 1 << minCode, eoi = clear + 1;
        int codeSize = minCode + 1, next = eoi + 1;
        int[] table = new int[1 << 20]; // hash: (prefix << 8 | byte) -> code + 1
        int[] tkeys = new int[1 << 20];
        int bitBuf = 0, bitCnt = 0;
        int[] st = {bitBuf, bitCnt};
        st = put(data, st, clear, codeSize);
        int prefix = idx.length > 0 ? idx[0] & 0xff : 0;
        for (int i = 1; i < idx.length; i++) {
            int c = idx[i] & 0xff;
            int k = (prefix << 8) | c;
            int h = (k * 0x9E3779B1 >>> 12) & ((1 << 20) - 1);
            int found = -1;
            while (table[h] != 0) { if (tkeys[h] == k) { found = table[h] - 1; break; } h = (h + 1) & ((1 << 20) - 1); }
            if (found >= 0) { prefix = found; continue; }
            st = put(data, st, prefix, codeSize);
            if (next < 4096) {
                table[h] = next + 1; tkeys[h] = k;
                if (next == (1 << codeSize) && codeSize < 12) codeSize++;
                next++;
            } else {
                st = put(data, st, clear, codeSize);
                Arrays.fill(table, 0); codeSize = minCode + 1; next = eoi + 1;
            }
            prefix = c;
        }
        st = put(data, st, prefix, codeSize);
        st = put(data, st, eoi, codeSize);
        if (st[1] > 0) data.write(st[0] & 0xff);
        byte[] b = data.toByteArray();
        for (int i = 0; i < b.length; i += 255) { int n = Math.min(255, b.length - i); o.write(n); o.write(b, i, n); }
        o.write(0);
    }

    private static int[] put(ByteArrayOutputStream o, int[] st, int code, int size) {
        int buf = st[0] | (code << st[1]), cnt = st[1] + size;
        while (cnt >= 8) { o.write(buf & 0xff); buf >>>= 8; cnt -= 8; }
        st[0] = buf; st[1] = cnt; return st;
    }
}

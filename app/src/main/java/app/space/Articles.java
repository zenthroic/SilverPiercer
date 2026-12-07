package app.space;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Offline articles from assets/articles.txt: topics split by "@@@@", blocks by "§". */
final class Articles {
    static final class Topic {
        final String title;
        final List<String> blocks = new ArrayList<>();
        Topic(String title) { this.title = title; }
        String full() { return join(blocks); }
    }

    private static List<Topic> topics;
    private static final Random RANDOM = new Random();

    private Articles() {}

    static synchronized List<Topic> all(Context c) {
        if (topics != null) return topics;
        List<Topic> list = new ArrayList<>();
        try (InputStream in = c.getAssets().open("articles.txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            for (String part : text.split("\n@@@@\n")) {
                part = part.trim();
                int nl = part.indexOf('\n');
                if (nl < 0) continue;
                Topic t = new Topic(part.substring(0, nl).trim());
                for (String b : part.substring(nl + 1).split("§")) {
                    b = b.trim();
                    if (!b.isEmpty()) t.blocks.add(b);
                }
                if (!t.blocks.isEmpty()) list.add(t);
            }
        } catch (Throwable ignored) {}
        topics = list;
        return list;
    }

    /** A "new" article: opening block of one topic plus random blocks from two other topics. */
    static String[] generate(Context c) {
        List<Topic> all = all(c);
        if (all.isEmpty()) return new String[]{"Articles", ""};
        Topic first = all.get(RANDOM.nextInt(all.size()));
        List<String> parts = new ArrayList<>();
        parts.add(first.blocks.get(0));
        List<Topic> others = new ArrayList<>(all);
        others.remove(first);
        for (int i = 0; i < 2 && !others.isEmpty(); i++) {
            Topic t = others.remove(RANDOM.nextInt(others.size()));
            parts.add(t.blocks.get(RANDOM.nextInt(t.blocks.size())));
        }
        return new String[]{first.title, join(parts)};
    }

    static List<Topic> search(Context c, String query) {
        String q = query.trim().toLowerCase();
        List<Topic> hits = new ArrayList<>();
        for (Topic t : all(c)) {
            if (t.title.toLowerCase().contains(q) || t.full().toLowerCase().contains(q)) hits.add(t);
        }
        return hits;
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(p);
        }
        return sb.toString();
    }
}

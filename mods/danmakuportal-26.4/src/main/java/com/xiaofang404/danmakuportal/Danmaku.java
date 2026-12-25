package com.xiaofang404.danmakuportal;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Set;

record Danmaku(String userId, String nickname, String avatar, String content) {
    static Danmaku parse(String json) throws IOException {
        String id = null, nick = null, face = "", text = null;
        Set<String> seen = new HashSet<>();
        try (var reader = new JsonReader(new StringReader(json))) {
            reader.setStrictness(Strictness.STRICT);
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (!seen.add(key)) throw new IllegalArgumentException();
                switch (key) {
                    case "userId" -> id = field(reader, 128);
                    case "nickname" -> nick = field(reader, 40);
                    case "avatar" -> {
                        if (reader.peek() == JsonToken.NULL) reader.nextNull();
                        else if (reader.peek() == JsonToken.STRING) face = reader.nextString().strip();
                        else throw new IllegalArgumentException();
                        if (face.length() > 2048) throw new IllegalArgumentException();
                    }
                    case "content" -> text = field(reader, 200);
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || id == null || nick == null || text == null)
                throw new IllegalArgumentException();
        }
        return new Danmaku(id, nick, face, text);
    }

    private static String field(JsonReader reader, int limit) throws IOException {
        if (reader.peek() != JsonToken.STRING) throw new IllegalArgumentException();
        String value = reader.nextString().strip();
        if (value.isBlank() || value.codePointCount(0, value.length()) > limit
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) || c == '§'
                    || Character.isSurrogate((char) c) && c <= 0xffff
                    || c >= 0x202a && c <= 0x202e || c >= 0x2066 && c <= 0x2069))
            throw new IllegalArgumentException();
        return value;
    }
}

package cn.gitstars.app.data.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import cn.gitstars.app.network.Json;

/** Frozen for the entire logical turn, including manual retries. */
record ChatRequest(String turnId, List<Message> messages) {
    record Message(String role, String content) {
        @Override public String toString() { return role; }
    }

    static boolean valid(String text) {
        return text != null && text.codePointCount(0, text.length()) <= 8000
                && text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }

    static ChatRequest create(List<ChatRepository.Turn> history, String question) {
        if (!valid(question)) throw new IllegalArgumentException("Invalid question");
        List<Message> messages = new ArrayList<>();
        messages.add(new Message("user", question));
        for (int i = history.size() - 1; i >= 0 && messages.size() + 2 <= 40; i--) {
            ChatRepository.Turn turn = history.get(i);
            if (turn.answer().phase() != ChatStreamReducer.Phase.DONE || !valid(turn.answer().text())) continue;
            messages.add(new Message("assistant", turn.answer().text()));
            messages.add(new Message("user", turn.question()));
        }
        Collections.reverse(messages);
        return new ChatRequest(UUID.randomUUID().toString(), Collections.unmodifiableList(messages));
    }

    JsonObject body(Long conversationId, boolean persistUser) {
        JsonObject body = Json.body("turnId", turnId);
        if (conversationId != null) body.addProperty("conversationId", conversationId);
        body.addProperty("persistUser", persistUser);
        JsonArray array = new JsonArray();
        for (Message item : messages) array.add(Json.body("role", item.role, "content", item.content));
        body.add("messages", array);
        return body;
    }
}

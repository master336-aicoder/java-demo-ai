package com.example.aichat.service.core;

import com.example.aichat.service.config.AiChatProperties;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Bounded, in-memory multi-turn conversation memory.
 *
 * <p>Deliberately simple and testable: no framework ChatMemory dependency, explicit
 * happens-before via per-conversation synchronization, bounded history and TTL so a
 * chat service cannot be used as an unbounded memory leak. For a clustered Spring
 * Cloud deployment, replace this component with a Redis-backed implementation —
 * the interface used by {@link ChatService} stays the same.</p>
 */
@Component
public class ConversationStore {

    public static final String DEFAULT_SYSTEM_PROMPT =
            "你是一个专业、简洁的 AI 助手。请基于事实回答，不确定时明确说明。";

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_\\-]{1,128}$");
    private static final int CLEANUP_EVERY_N_ACCESS = 64;

    private final ConcurrentHashMap<String, Conversation> conversations = new ConcurrentHashMap<>();
    private final AtomicInteger accessCounter = new AtomicInteger();
    private final int maxMessages;
    private final Duration ttl;
    private final int maxConversations;

    public ConversationStore(AiChatProperties props) {
        // Keep user/assistant pairs intact.
        this.maxMessages = Math.max(2, (props.getMaxHistoryMessages() / 2) * 2);
        this.ttl = props.getConversationTtl();
        this.maxConversations = props.getMaxConversations();
    }

    /** Never trust a client-supplied id as a map key verbatim. */
    public String resolve(String requestedId) {
        return (requestedId != null && SAFE_ID.matcher(requestedId).matches())
                ? requestedId
                : UUID.randomUUID().toString();
    }

    /** Full prompt for a new turn: system message + bounded history. */
    public List<Message> snapshot(String conversationId, String systemPrompt) {
        maybeCleanup();
        Conversation conversation = conversations.computeIfAbsent(conversationId,
                id -> new Conversation(maxMessages));
        return conversation.snapshot(StringUtils.hasText(systemPrompt)
                ? systemPrompt : DEFAULT_SYSTEM_PROMPT);
    }

    /** Record a completed turn (used after both blocking and streaming calls finish). */
    public void appendTurn(String conversationId, String userText, String assistantText) {
        // Create on demand: a caller must never be able to silently drop a turn just
        // because snapshot() was not invoked first.
        Conversation conversation = conversations.computeIfAbsent(conversationId,
                id -> new Conversation(maxMessages));
        conversation.append(userText, assistantText);
    }

    public void clear(String conversationId) {
        conversations.remove(conversationId);
    }

    public int size() {
        return conversations.size();
    }

    private void maybeCleanup() {
        if (accessCounter.incrementAndGet() % CLEANUP_EVERY_N_ACCESS != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long ttlMillis = ttl.toMillis();
        conversations.entrySet().removeIf(e -> now - e.getValue().lastAccess() > ttlMillis);

        while (conversations.size() > maxConversations) {
            String oldest = null;
            long oldestAccess = Long.MAX_VALUE;
            for (var entry : conversations.entrySet()) {
                long access = entry.getValue().lastAccess();
                if (access < oldestAccess) {
                    oldestAccess = access;
                    oldest = entry.getKey();
                }
            }
            if (oldest == null) {
                break;
            }
            conversations.remove(oldest);
        }
    }

    private static final class Conversation {
        private final int maxMessages;
        private final List<Message> history = new ArrayList<>();
        private volatile long lastAccess = System.currentTimeMillis();

        private Conversation(int maxMessages) {
            this.maxMessages = maxMessages;
        }

        long lastAccess() {
            return lastAccess;
        }

        synchronized List<Message> snapshot(String systemPrompt) {
            lastAccess = System.currentTimeMillis();
            List<Message> messages = new ArrayList<>(history.size() + 1);
            messages.add(new SystemMessage(systemPrompt));
            messages.addAll(history);
            return List.copyOf(messages);
        }

        synchronized void append(String userText, String assistantText) {
            lastAccess = System.currentTimeMillis();
            history.add(new UserMessage(userText));
            history.add(new AssistantMessage(assistantText));
            while (history.size() > maxMessages) {
                history.remove(0);
            }
        }
    }
}

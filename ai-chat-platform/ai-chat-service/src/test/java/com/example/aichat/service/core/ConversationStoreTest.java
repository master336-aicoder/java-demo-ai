package com.example.aichat.service.core;

import com.example.aichat.service.config.AiChatProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ConversationStoreTest {

    private static ConversationStore store(int maxHistory, Duration ttl, int maxConversations) {
        AiChatProperties props = new AiChatProperties();
        props.setMaxHistoryMessages(maxHistory);
        props.setConversationTtl(ttl);
        props.setMaxConversations(maxConversations);
        return new ConversationStore(props);
    }

    @Test
    void unsafeClientIdsAreNeverUsedAsMapKeys() {
        ConversationStore store = store(4, Duration.ofHours(1), 10);
        assertNotEquals("../etc/passwd", store.resolve("../etc/passwd"));
        assertNotEquals("x".repeat(500), store.resolve("x".repeat(500)));
        assertNotEquals(store.resolve(null), store.resolve(null));
        assertTrue(store.resolve("abc-123_XY").equals("abc-123_XY"));
    }

    @Test
    void snapshotAlwaysStartsWithSystemMessage() {
        ConversationStore store = store(4, Duration.ofHours(1), 10);
        List<Message> messages = store.snapshot("c1", null);
        assertEquals(1, messages.size());
        assertInstanceOf(org.springframework.ai.chat.messages.SystemMessage.class, messages.get(0));
    }

    @Test
    void customSystemPromptIsUsed() {
        ConversationStore store = store(4, Duration.ofHours(1), 10);
        List<Message> messages = store.snapshot("c1", "只回答数字");
        assertEquals("只回答数字", messages.get(0).getText());
    }

    @Test
    void historyIsBoundedAndKeepsUserAssistantPairs() {
        ConversationStore store = store(4, Duration.ofHours(1), 10);
        for (int i = 1; i <= 5; i++) {
            store.appendTurn("c1", "q" + i, "a" + i);
        }
        List<Message> messages = store.snapshot("c1", null);
        // 1 system + at most 4 history messages
        assertEquals(5, messages.size());
        assertEquals("q4", messages.get(1).getText());
        assertEquals("a4", messages.get(2).getText());
        assertEquals("q5", messages.get(3).getText());
        assertEquals("a5", messages.get(4).getText());
    }

    @Test
    void expiredConversationsAreEvicted() throws InterruptedException {
        ConversationStore store = store(4, Duration.ofMillis(1), 10);
        store.snapshot("old", null);
        store.appendTurn("old", "q", "a");
        Thread.sleep(10);
        // Cleanup runs every 64 accesses; use a different conversation id.
        for (int i = 0; i < 64; i++) {
            store.snapshot("fresh", null);
        }
        assertEquals(1, store.size(), "expired conversation should be evicted");
    }

    @Test
    void concurrentAppendsNeverExceedBound() throws InterruptedException {
        ConversationStore store = store(6, Duration.ofHours(1), 10);
        int threads = 8;
        int perThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            final int id = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        store.appendTurn("shared", "q" + id + "-" + i, "a" + id + "-" + i);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertEquals(7, store.snapshot("shared", null).size(), "1 system + 6 bounded history");
    }
}

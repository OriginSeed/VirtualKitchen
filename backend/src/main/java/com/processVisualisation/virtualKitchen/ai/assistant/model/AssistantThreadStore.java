package com.processVisualisation.virtualKitchen.ai.assistant.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Writes to the saved conversations. Every write changes only what it is about, in one update, so messages sent from
 * two tabs or devices at the same time are all kept.
 */
@Component
public class AssistantThreadStore {

    private static final Logger log = LoggerFactory.getLogger(AssistantThreadStore.class);

    private final MongoTemplate mongoTemplate;

    public AssistantThreadStore(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** Adds messages to {@code thread}, starting it when it isn't saved yet, and keeps the latest ones. */
    public void append(AssistantThread thread, Instant now, AssistantThread.Message... added) {
        try {
            upsert(thread, now, added);
        } catch (DuplicateKeyException startedMeanwhile) {
            // The conversation's first message was saved from two places at once: the thread exists now.
            upsert(thread, now, added);
        }
    }

    private void upsert(AssistantThread thread, Instant now, AssistantThread.Message... added) {
        mongoTemplate.upsert(threadQuery(thread), appendUpdate(now, added), AssistantThread.class);
    }

    static Query threadQuery(AssistantThread thread) {
        return query(where("userId").is(thread.getUserId()).and("scope").is(thread.getScope())
                .and("recipeId").is(thread.getRecipeId()).and("conversationId").is(thread.getConversationId()));
    }

    static Update appendUpdate(Instant now, AssistantThread.Message... added) {
        return new Update().setOnInsert("createdAt", now).set("updatedAt", now)
                .push("messages").slice(-AssistantThread.MAX_MESSAGES).each((Object[]) added);
    }

    /** @return false when the message is no longer in the thread */
    public boolean markApplied(String threadId, String messageId, AssistantThread.Applied applied, Instant now) {
        return mongoTemplate.updateFirst(messageQuery(threadId, messageId), appliedUpdate(applied, now), AssistantThread.class)
                .getMatchedCount() > 0;
    }

    static Query messageQuery(String threadId, String messageId) {
        return query(where("_id").is(threadId).and("messages.id").is(messageId));
    }

    static Update appliedUpdate(AssistantThread.Applied applied, Instant now) {
        return new Update().set("messages.$.applied", applied).set("updatedAt", now);
    }

    /** The former index would refuse a user's second conversation about a new recipe. */
    @EventListener(ApplicationReadyEvent.class)
    public void dropFormerIndex() {
        try {
            IndexOperations indexes = mongoTemplate.indexOps(AssistantThread.class);
            if (indexes.getIndexInfo().stream().anyMatch(index -> AssistantThread.FORMER_INDEX.equals(index.getName()))) {
                indexes.dropIndex(AssistantThread.FORMER_INDEX);
                log.info("event=assistant_thread_index_replaced dropped={}", AssistantThread.FORMER_INDEX);
            }
        } catch (RuntimeException e) {
            log.warn("event=assistant_thread_index_not_replaced errorType={}", e.getClass().getSimpleName());
        }
    }
}

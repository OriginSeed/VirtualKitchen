package com.processVisualisation.virtualKitchen.ai.assistant.model;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.convert.QueryMapper;
import org.springframework.data.mongodb.core.convert.UpdateMapper;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.mapping.MongoPersistentEntity;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the updates against Spring Data's mapping: they must reach the fields a stored conversation really has. */
class AssistantThreadStoreTest {

    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

    private MappingMongoConverter converter;
    private MongoPersistentEntity<?> entity;

    @BeforeEach
    void setUp() {
        MongoCustomConversions conversions = new MongoCustomConversions(List.of());
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        entity = context.getRequiredPersistentEntity(AssistantThread.class);
    }

    @Test
    void appendingPushesTheMessagesAndKeepsTheLatest() {
        Document push = map(AssistantThreadStore.appendUpdate(NOW, message("u1", "What about ghee?"), message("a1", "Use less.")))
                .get("$push", Document.class).get("messages", Document.class);

        assertThat(push).containsEntry("$slice", -AssistantThread.MAX_MESSAGES);
        assertThat(push.getList("$each", Document.class)).extracting(message -> message.get("text"))
                .containsExactly("What about ghee?", "Use less.");
    }

    @Test
    void aPushedMessageReadsBackAsItWas() {
        AssistantThread.Message reply = message("a1", "Use less.");
        reply.setSuggestions(List.of(new AssistantThread.Suggestion("s1", "Halve the salt", "REDUCE", "Less sodium.", null)));
        Document stored = map(AssistantThreadStore.appendUpdate(NOW, reply))
                .get("$push", Document.class).get("messages", Document.class).getList("$each", Document.class).get(0);

        AssistantThread read = converter.read(AssistantThread.class, new Document("messages", List.of(stored)));

        assertThat(read.getMessages()).containsExactly(reply);
    }

    @Test
    void applyingAnAnswerChangesOnlyThatMessage() {
        AssistantThread thread = new AssistantThread();
        thread.getMessages().add(message("a1", "Use less."));
        Document stored = new Document();
        converter.write(thread, stored);
        String idField = stored.getList("messages", Document.class).get(0).containsKey("_id") ? "_id" : "id";

        Document query = new QueryMapper(converter).getMappedObject(
                AssistantThreadStore.messageQuery("658ab8f1c2a4d5e6f7a8b9c0", "a1").getQueryObject(), entity);
        Document update = map(AssistantThreadStore.appliedUpdate(new AssistantThread.Applied(List.of("s1"), 3L, 2, NOW), NOW));

        assertThat(query).containsEntry("messages." + idField, "a1");
        assertThat(update.get("$set", Document.class)).containsKeys("messages.$.applied", "updatedAt");
    }

    @Test
    void aConversationIsFoundByTheRecipeItIsAbout() {
        AssistantThread thread = new AssistantThread();
        thread.setUserId(7L);
        thread.setScope(AssistantScope.CREATE);
        thread.setConversationId("tab-1");

        Document query = new QueryMapper(converter).getMappedObject(AssistantThreadStore.threadQuery(thread).getQueryObject(), entity);

        assertThat(query).containsEntry("userId", 7L).containsEntry("scope", "CREATE").containsEntry("recipeId", null)
                .containsEntry("conversationId", "tab-1");
    }

    private Document map(org.springframework.data.mongodb.core.query.Update update) {
        return new UpdateMapper(converter).getMappedObject(update.getUpdateObject(), entity);
    }

    private static AssistantThread.Message message(String id, String text) {
        AssistantThread.Message message = new AssistantThread.Message();
        message.setId(id);
        message.setRole(AssistantThread.Role.ASSISTANT);
        message.setText(text);
        message.setCreatedAt(NOW);
        return message;
    }
}

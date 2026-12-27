package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/** Reads and writes {@link CookTranslation}. At most one run at a time holds a recipe's language. */
@Component
public class CookTranslationStore {

    private final MongoTemplate mongoTemplate;

    public CookTranslationStore(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public Optional<CookTranslation> find(Long recipeId, CookLanguage language) {
        return Optional.ofNullable(mongoTemplate.findById(CookTranslation.idOf(recipeId, language), CookTranslation.class));
    }

    public List<CookTranslation> findByRecipeId(Long recipeId) {
        return mongoTemplate.find(Query.query(where("recipeId").is(recipeId)), CookTranslation.class);
    }

    /** Takes the recipe's language for one run. @return false while another run holds it */
    public boolean claim(Long recipeId, CookLanguage language, String token, Instant now, Instant until) {
        String id = CookTranslation.idOf(recipeId, language);
        Criteria free = new Criteria().orOperator(where("runningUntil").is(null), where("runningUntil").lt(now));
        Update run = new Update().set("runToken", token).set("runningUntil", until);
        if (mongoTemplate.updateFirst(Query.query(where("_id").is(id).andOperator(free)), run, CookTranslation.class).getMatchedCount() > 0) {
            return true;
        }
        CookTranslation first = new CookTranslation();
        first.setId(id);
        first.setRecipeId(recipeId);
        first.setLanguage(language.code());
        first.setRunToken(token);
        first.setRunningUntil(until);
        return insertIfAbsent(first);
    }

    /** Stores the texts. @return false when another run took over or the recipe was deleted meanwhile */
    public boolean save(Long recipeId, CookLanguage language, String token, List<CookTranslation.Item> items, Instant now) {
        return mongoTemplate.updateFirst(ofRun(recipeId, language, token),
                new Update().set("items", items).set("updatedAt", now), CookTranslation.class).getMatchedCount() > 0;
    }

    /** Ends a run; the texts stay. */
    public void release(Long recipeId, CookLanguage language, String token) {
        mongoTemplate.updateFirst(ofRun(recipeId, language, token),
                new Update().unset("runToken").unset("runningUntil"), CookTranslation.class);
    }

    public boolean insertIfAbsent(CookTranslation translation) {
        try {
            mongoTemplate.insert(translation);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    public void deleteByRecipeIds(Collection<Long> recipeIds) {
        mongoTemplate.remove(Query.query(where("recipeId").in(recipeIds)), CookTranslation.class);
    }

    private static Query ofRun(Long recipeId, CookLanguage language, String token) {
        return Query.query(where("_id").is(CookTranslation.idOf(recipeId, language)).and("runToken").is(token));
    }
}

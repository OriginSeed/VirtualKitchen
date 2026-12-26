package com.processVisualisation.virtualKitchen.admin.users;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.billing.CreditPurchaseService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminUserServiceTest {

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final CreditService credits = mock(CreditService.class);
    private final CreditPurchaseService purchases = mock(CreditPurchaseService.class);
    private final AdminUserService service = new AdminUserService(mongo, credits, purchases);

    @Test
    void search_takesTheTextLiterally_andPages() {
        Query query = search("a.b(", 2, 500);

        assertTrue(query.getQueryObject().toJson().contains("\\\\Qa.b(\\\\E"), query.getQueryObject().toJson());
        assertFalse(query.getQueryObject().toJson().contains("_id"));
        assertEquals(AdminUserService.MAX_PAGE_SIZE, query.getLimit());
        assertEquals(2L * AdminUserService.MAX_PAGE_SIZE, query.getSkip());
    }

    @Test
    void search_findsAnId_andListsEveryoneWhenBlank() {
        assertTrue(search(" 42 ", 0, 25).getQueryObject().toJson().contains("\"_id\""));
        assertTrue(search("  ", -1, 25).getQueryObject().isEmpty());
        assertTrue(search(null, 0, 0).getQueryObject().isEmpty());
    }

    @Test
    void details_ofAUserWithoutCredits_doesNotOpenAnAccount() {
        User user = new User();
        user.setId(7L);
        when(mongo.findById(7L, User.class)).thenReturn(user);
        when(credits.findAccount(7L)).thenReturn(Optional.empty());

        assertNull(service.details(7L).credits());
        verify(credits, never()).getOrCreateAccount(anyLong());
    }

    @Test
    void details_ofAnUnknownUser_isNotFound() {
        assertThrows(NoSuchElementException.class, () -> service.details(99L));
    }

    private Query search(String text, int page, int size) {
        MongoTemplate template = mock(MongoTemplate.class);
        when(template.find(any(Query.class), eq(User.class))).thenReturn(List.of());
        new AdminUserService(template, credits, purchases).search(text, page, size);
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(template).find(query.capture(), eq(User.class));
        return query.getValue();
    }
}

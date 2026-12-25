package cn.gitstars.app.data.compare;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static cn.gitstars.app.data.compare.CompareBasket.Result.*;
import static org.junit.Assert.*;

public class CompareBasketTest {
    private final List<List<String>> changes = new ArrayList<>();
    private final CompareBasket basket = new CompareBasket(changes::add);

    @Test public void selectionIsOrderedCaseInsensitiveAndBounded() {
        assertEquals(ADDED, basket.add(1, "Sample/Notes"));
        assertEquals(DUPLICATE, basket.add(2, "sample/NOTES"));
        assertEquals(ADDED, basket.add(3, "other/memo"));
        List<String> submitted = basket.snapshot();
        assertEquals(ADDED, basket.add(4, "other/a"));
        assertEquals(ADDED, basket.add(5, "other/b"));
        assertEquals(FULL, basket.add(6, "other/c"));
        assertEquals(DUPLICATE, basket.add(1, "sample/notes"));
        assertEquals(4, changes.size());
        assertEquals(List.of("Sample/Notes", "other/memo", "other/a", "other/b"), basket.snapshot());
        basket.remove("SAMPLE/notes");
        assertEquals(ADDED, basket.add(6, "other/c"));
        assertEquals("other/c", basket.snapshot().get(3));
        basket.clear();
        assertTrue(basket.snapshot().isEmpty());
        assertEquals(List.of("Sample/Notes", "other/memo"), submitted);
        assertThrows(UnsupportedOperationException.class, submitted::clear);
    }

    @Test public void rejectsUnindexedAndMalformedNames() {
        for (long id : new long[]{0, -2}) assertEquals(INVALID, basket.add(id, "owner/repo"));
        assertEquals(INVALID, basket.add(1, null));
        for (String name : List.of("", "one", "a/", "a/../b", "../x", "a/ b", "/x", "a/b/c")) {
            assertEquals(INVALID, basket.add(1, name));
        }
        assertTrue(changes.isEmpty());
    }

    @Test public void requiresTwoToFourAndANonBlankRequirement() {
        var model = new CompareRepository(basket, Runnable::run, state -> {}, (api, error) -> {}, () -> {});
        model.edit("sample");
        assertFalse(model.ready());
        basket.add(1, "a/x");
        assertFalse(model.ready());
        basket.add(2, "a/y");
        assertTrue(model.ready());
        basket.add(3, "a/z");
        basket.add(4, "a/q");
        assertTrue(model.ready());
        for (String draft : List.of("", " \n", "\u3000\u00a0", "🌻".repeat(4001))) {
            model.edit(draft);
            assertFalse(model.ready());
        }
        model.edit("🌻".repeat(4000));
        assertTrue(model.ready());
        basket.clear();
        assertFalse(model.ready());
    }
}

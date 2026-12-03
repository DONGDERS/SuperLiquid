package io.github.liuran001.mmliquidglass;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class NavigationSelectionHandoffTest {
    @Test public void releaseKeepsTargetWhileHostStillReportsOrigin() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L);
        state = state.reconcile("home", 800L);
        assertEquals("library", state.selectedOr("home"));
        assertTrue(state.isPending());
    }

    @Test public void acknowledgementHandsControlBackToHostWithoutMovingSelection() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L).reconcile("library", 600L);
        assertFalse(state.isPending());
        assertEquals("library", state.selectedOr("library"));
        assertEquals("home", state.reconcile("home", 700L).selectedOr("home"));
    }

    @Test public void unconfirmedClickFallsBackOnlyAtDeadline() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L);
        assertEquals("library", state.reconcile("home", state.deadline() - 1).selectedOr("home"));
        assertEquals("home", state.reconcile("home", state.deadline()).selectedOr("home"));
    }

    @Test public void duplicateForwardedClickDoesNotExtendDeadline() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L);
        assertSame(state, state.request("library", "home", 700L));
    }

    @Test public void unrelatedHostNavigationOverridesPendingGesture() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L).reconcile("search", 200L);
        assertFalse(state.isPending());
        assertEquals("search", state.selectedOr("search"));
    }

    @Test public void rapidGesturesIgnoreEarlierRequestsLateAcknowledgement() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L).request("search", "home", 200L);
        state = state.reconcile("library", 300L);
        assertEquals("search", state.selectedOr("library"));
        state = state.reconcile("search", 400L);
        assertFalse(state.isPending());
    }

    @Test public void rapidReturnToOriginStillWaitsForLatestRequest() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L).request("home", "library", 200L);
        assertEquals("home", state.reconcile("library", 300L).selectedOr("library"));
    }

    @Test public void temporarilyMissingHostSelectionDoesNotHidePendingCapsule() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L).reconcile(null, 200L);
        assertEquals("library", state.selectedOr(null));
    }

    @Test public void selectedTabTapDoesNotCreatePendingWork() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        assertFalse(state.request("home", "home", 100L).isPending());
    }

    @Test public void keysRatherThanSlotPositionsSurviveReorder() {
        Object home = new Object();
        Object library = new Object();
        NavigationSelectionHandoff<Object> state = new NavigationSelectionHandoff<>();
        state = state.request(library, home, 100L);
        Object selected = state.reconcile(home, 200L).selectedOr(home);
        assertEquals(1, List.of(home, library).indexOf(selected));
        assertEquals(0, List.of(library, home).indexOf(selected));
    }

    @Test public void newHierarchyStartsWithoutOldPendingTarget() {
        NavigationSelectionHandoff<String> state = new NavigationSelectionHandoff<>();
        state = state.request("library", "home", 100L);
        assertTrue(state.isPending());
        state = new NavigationSelectionHandoff<>();
        assertFalse(state.isPending());
        assertEquals("search", state.selectedOr("search"));
    }
}

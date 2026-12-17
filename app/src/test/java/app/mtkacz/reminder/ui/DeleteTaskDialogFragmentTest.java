package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DeleteTaskDialogFragmentTest {

    @ParameterizedTest
    @CsvSource({
            "false, false, true",
            "false, true, true",
            "true, false, false",
            "true, true, true"
    })
    void resolveDeleteAllAlwaysDeletesAllForOneTimeAndHonorsChoiceForRecurring(
            boolean isRecurring,
            boolean deleteSeriesSelected,
            boolean expectedDeleteAll
    ) {
        assertEquals(
                expectedDeleteAll,
                DeleteTaskDialogFragment.resolveDeleteAll(isRecurring, deleteSeriesSelected)
        );
    }
}

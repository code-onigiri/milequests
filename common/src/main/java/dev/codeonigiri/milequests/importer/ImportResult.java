package dev.codeonigiri.milequests.importer;

import dev.codeonigiri.milequests.data.QuestStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public record ImportResult(int chapters, int quests, List<String> warnings) {
    public static final String REPORT = "import-report.txt";

    public ImportResult {
        warnings = List.copyOf(warnings);
    }

    public void writeReport(Path root) throws IOException {
        Files.createDirectories(root);
        StringBuilder report = new StringBuilder("Imported " + chapters + " chapters and " + quests + " quests.\n");
        for (String warning : warnings) {
            report.append("- ").append(warning).append('\n');
        }
        QuestStore.writeAtomically(root.resolve(REPORT), report.toString());
    }
}

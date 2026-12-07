import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.PrintStream;

import com.npcterre.gymapp.quicklog.NotationParser;
import com.npcterre.gymapp.quicklog.ParsedSet;

/** Pasa cada línea de un fichero por el NotationParser del backend y vuelca el resultado (ver test_paridad_java.py). */
public class VolcarParser {
    public static void main(String[] args) throws Exception {
        NotationParser parser = new NotationParser();
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        for (String line : Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            var parsed = parser.parse(line);
            StringBuilder sb = new StringBuilder(parsed.exerciseText()).append('|');
            for (ParsedSet s : parsed.sets()) {
                sb.append(s.weightKg().stripTrailingZeros().toPlainString()).append(',')
                  .append(s.reps()).append(',')
                  .append(s.rir() == null ? "-" : s.rir().stripTrailingZeros().toPlainString()).append(',')
                  .append(s.type()).append(',').append(s.raw()).append(';');
            }
            out.println(sb.append('|').append(String.join("~", parsed.warnings())));
        }
    }
}

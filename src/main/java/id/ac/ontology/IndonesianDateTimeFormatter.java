package id.ac.ontology;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Formats ISO date, time, and dateTime literals from the RDF ontology into
 * natural Indonesian representations such as "Senin, 2 Februari 2027 Pukul 10.00"
 * or "Senin, 20 Oktober 2025".
 */
public final class IndonesianDateTimeFormatter {

    private static final Map<DayOfWeek, String> DAYS_ID = Map.of(
            DayOfWeek.MONDAY, "Senin",
            DayOfWeek.TUESDAY, "Selasa",
            DayOfWeek.WEDNESDAY, "Rabu",
            DayOfWeek.THURSDAY, "Kamis",
            DayOfWeek.FRIDAY, "Jumat",
            DayOfWeek.SATURDAY, "Sabtu",
            DayOfWeek.SUNDAY, "Minggu"
    );

    private static final String[] MONTHS_ID = {
            "", "Januari", "Februari", "Maret", "April", "Mei", "Juni",
            "Juli", "Agustus", "September", "Oktober", "November", "Desember"
    };

    private static final Pattern ISO_DATETIME = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})?$"
    );
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern TIME_ONLY = Pattern.compile("^\\d{2}:\\d{2}(?::\\d{2})?$");

    private IndonesianDateTimeFormatter() {
    }

    /**
     * Formats a literal value if its datatype, predicate name, or ISO pattern
     * represents a date, time, or dateTime. Otherwise returns the original value.
     */
    public static String formatLiteral(String value, String datatypeLocal, String predicateLocal) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();

        boolean isDateTimeType = "dateTime".equalsIgnoreCase(datatypeLocal)
                || ISO_DATETIME.matcher(trimmed).matches();
        if (isDateTimeType) {
            String formatted = tryFormatDateTime(trimmed);
            if (formatted != null) {
                return formatted;
            }
        }

        boolean isDateType = "date".equalsIgnoreCase(datatypeLocal)
                || ISO_DATE.matcher(trimmed).matches();
        if (isDateType) {
            String formatted = tryFormatDate(trimmed);
            if (formatted != null) {
                return formatted;
            }
        }

        boolean isTimeType = "JamType".equalsIgnoreCase(datatypeLocal)
                || "time".equalsIgnoreCase(datatypeLocal)
                || (predicateLocal != null && (predicateLocal.startsWith("jam") || predicateLocal.toLowerCase().contains("waktu")))
                || TIME_ONLY.matcher(trimmed).matches();
        if (isTimeType && TIME_ONLY.matcher(trimmed).matches()) {
            String formatted = tryFormatTime(trimmed);
            if (formatted != null) {
                return formatted;
            }
        }

        return value;
    }

    public static String tryFormatDateTime(String raw) {
        try {
            LocalDateTime ldt;
            if (raw.endsWith("Z") || raw.matches(".*[+-]\\d{2}:\\d{2}$")) {
                ldt = OffsetDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toLocalDateTime();
            } else {
                ldt = LocalDateTime.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            }
            String datePart = formatLocalDate(ldt.toLocalDate());
            LocalTime time = ldt.toLocalTime();
            if (time.getHour() == 0 && time.getMinute() == 0 && time.getSecond() == 0) {
                return datePart;
            }
            return datePart + " " + formatLocalTime(time);
        } catch (DateTimeParseException ex) {
            try {
                ZonedDateTime zdt = ZonedDateTime.parse(raw, DateTimeFormatter.ISO_DATE_TIME);
                LocalDateTime ldt = zdt.toLocalDateTime();
                String datePart = formatLocalDate(ldt.toLocalDate());
                LocalTime time = ldt.toLocalTime();
                if (time.getHour() == 0 && time.getMinute() == 0 && time.getSecond() == 0) {
                    return datePart;
                }
                return datePart + " " + formatLocalTime(time);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
    }

    public static String tryFormatDate(String raw) {
        try {
            LocalDate date = LocalDate.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE);
            return formatLocalDate(date);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    public static String tryFormatTime(String raw) {
        try {
            LocalTime time = LocalTime.parse(raw);
            return formatLocalTime(time);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    public static String formatLocalDate(LocalDate date) {
        String dayName = DAYS_ID.getOrDefault(date.getDayOfWeek(), "");
        String monthName = MONTHS_ID[date.getMonthValue()];
        return dayName + ", " + date.getDayOfMonth() + " " + monthName + " " + date.getYear();
    }

    public static String formatLocalTime(LocalTime time) {
        return String.format("Pukul %02d.%02d", time.getHour(), time.getMinute());
    }
}

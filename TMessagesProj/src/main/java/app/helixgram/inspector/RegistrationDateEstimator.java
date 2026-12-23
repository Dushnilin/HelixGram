package app.helixgram.inspector;

import org.telegram.messenger.LocaleController;

import java.util.Locale;

public final class RegistrationDateEstimator {

    private static final class Anchor {
        final long userId;
        final int year;
        final int month;

        Anchor(long userId, int year, int month) {
            this.userId = userId;
            this.year = year;
            this.month = month;
        }

        int totalMonths() {
            return year * 12 + (month - 1);
        }
    }

    private static final Anchor[] ANCHORS = {
            new Anchor(1_000_000L, 2013, 8),
            new Anchor(10_000_000L, 2014, 1),
            new Anchor(40_000_000L, 2014, 6),
            new Anchor(75_000_000L, 2015, 1),
            new Anchor(120_000_000L, 2015, 7),
            new Anchor(180_000_000L, 2016, 1),
            new Anchor(260_000_000L, 2016, 8),
            new Anchor(340_000_000L, 2017, 2),
            new Anchor(430_000_000L, 2017, 9),
            new Anchor(530_000_000L, 2018, 3),
            new Anchor(650_000_000L, 2018, 9),
            new Anchor(780_000_000L, 2019, 3),
            new Anchor(920_000_000L, 2019, 9),
            new Anchor(1_100_000_000L, 2020, 3),
            new Anchor(1_320_000_000L, 2020, 9),
            new Anchor(1_600_000_000L, 2021, 3),
            new Anchor(1_950_000_000L, 2021, 8),
            new Anchor(5_050_000_000L, 2022, 1),
            new Anchor(5_450_000_000L, 2022, 7),
            new Anchor(5_850_000_000L, 2023, 1),
            new Anchor(6_250_000_000L, 2023, 7),
            new Anchor(6_700_000_000L, 2024, 1),
            new Anchor(7_150_000_000L, 2024, 8),
            new Anchor(7_600_000_000L, 2025, 3),
            new Anchor(8_050_000_000L, 2025, 10),
            new Anchor(8_500_000_000L, 2026, 6)
    };

    private static final String[] EN_MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    private static final String[] RU_MONTHS = {
            "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
            "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    };

    private RegistrationDateEstimator() {
    }

    public static String estimate(long userId) {
        if (userId <= 0L) {
            return "";
        }

        int estimatedTotalMonths;
        Anchor first = ANCHORS[0];
        Anchor last = ANCHORS[ANCHORS.length - 1];

        if (userId <= first.userId) {
            estimatedTotalMonths = first.totalMonths();
        } else if (userId >= last.userId) {
            estimatedTotalMonths = last.totalMonths();
        } else {
            estimatedTotalMonths = last.totalMonths();
            for (int i = 0; i < ANCHORS.length - 1; i++) {
                Anchor a = ANCHORS[i];
                Anchor b = ANCHORS[i + 1];
                if (userId >= a.userId && userId <= b.userId) {
                    double ratio = (double) (userId - a.userId) / (double) (b.userId - a.userId);
                    double interpolated = a.totalMonths() + ratio * (b.totalMonths() - a.totalMonths());
                    estimatedTotalMonths = (int) Math.round(interpolated);
                    break;
                }
            }
        }

        int year = estimatedTotalMonths / 12;
        int monthIndex = Math.max(0, Math.min(11, estimatedTotalMonths % 12));
        String monthName = isRussianLocale() ? RU_MONTHS[monthIndex] : EN_MONTHS[monthIndex];
        return "~" + monthName + " " + year;
    }

    private static boolean isRussianLocale() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        if (locale == null) {
            locale = Locale.getDefault();
        }
        if (locale == null) {
            return false;
        }
        String lang = locale.getLanguage();
        return lang != null && lang.toLowerCase(Locale.US).startsWith("ru");
    }
}

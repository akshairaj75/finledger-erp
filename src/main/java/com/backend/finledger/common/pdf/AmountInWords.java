package com.backend.finledger.common.pdf;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;

/**
 * Converts monetary amounts into English words including currency subunits (e.g., Halalas for SAR).
 */
public final class AmountInWords {

    private static final String[] UNITS = {
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
            "Seventeen", "Eighteen", "Nineteen"
    };

    private static final String[] TENS = {
            "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    };

    private static final String[] SCALES = {"", "Thousand", "Million", "Billion", "Trillion"};

    private record CurrencyNames(String majorSingular, String majorPlural, String minorSingular, String minorPlural) {}

    private record ArabicCurrencyUnit(
            String singular,
            String dual,
            String plural3To10,
            String singularAccusative,
            boolean feminine
    ) {}

    private record ArabicCurrencyNames(ArabicCurrencyUnit major, ArabicCurrencyUnit minor) {}

    private static final Map<String, CurrencyNames> CURRENCIES = Map.of(
            "SAR", new CurrencyNames("Saudi Riyal", "Saudi Riyals", "Halala", "Halalas"),
            "AED", new CurrencyNames("UAE Dirham", "UAE Dirhams", "Fils", "Fils"),
            "USD", new CurrencyNames("US Dollar", "US Dollars", "Cent", "Cents"),
            "EUR", new CurrencyNames("Euro", "Euros", "Cent", "Cents"),
            "GBP", new CurrencyNames("British Pound", "British Pounds", "Penny", "Pence"),
            "INR", new CurrencyNames("Indian Rupee", "Indian Rupees", "Paisa", "Paise")
    );

    private static final Map<String, ArabicCurrencyNames> AR_CURRENCIES = Map.of(
            "SAR", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("ريال سعودي", "ريالان سعوديان", "ريالات سعودية", "ريالاً سعودياً", false),
                    new ArabicCurrencyUnit("هللة", "هللتان", "هللات", "هللةً", true)),
            "AED", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("درهم إماراتي", "درهمان إماراتيان", "دراهم إماراتية", "درهماً إماراتياً", false),
                    new ArabicCurrencyUnit("فلس", "فلسان", "فلسات", "فلساً", false)),
            "USD", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("دولار أمريكي", "دولاران أمريكيان", "دولارات أمريكية", "دولاراً أمريكياً", false),
                    new ArabicCurrencyUnit("سنت", "سنتان", "سنتات", "سنتاً", false)),
            "EUR", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("يورو", "يورو", "يورو", "يورو", false),
                    new ArabicCurrencyUnit("سنت", "سنتان", "سنتات", "سنتاً", false)),
            "GBP", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("جنيه إسترليني", "جنيهان إسترلينيان", "جنيهات إسترلينية", "جنيهاً إسترلينياً", false),
                    new ArabicCurrencyUnit("بنس", "بنسان", "بنسات", "بنساً", false)),
            "INR", new ArabicCurrencyNames(
                    new ArabicCurrencyUnit("روبية هندية", "روبيتان هنديتان", "روبيات هندية", "روبيةً هنديةً", true),
                    new ArabicCurrencyUnit("بيسة", "بيستان", "بيسات", "بيسةً", true))
    );

    private AmountInWords() {}

    public static String toWords(BigDecimal amount, String currencyCode) {
        if (amount == null) {
            amount = BigDecimal.ZERO;
        }
        BigDecimal normalized = amount.abs().setScale(2, RoundingMode.HALF_UP);
        long whole = normalized.longValue();
        int fraction = normalized.remainder(BigDecimal.ONE).movePointRight(2).intValue();

        String code = currencyCode != null && !currencyCode.isBlank()
                ? currencyCode.trim().toUpperCase(Locale.ROOT)
                : "SAR";
        CurrencyNames names = CURRENCIES.getOrDefault(
                code, new CurrencyNames(code, code, "Halala", "Halalas"));

        String wholeWords = whole == 0 ? "Zero" : convertLong(whole);
        String majorUnit = whole == 1 ? names.majorSingular() : names.majorPlural();

        String minorWords = fraction == 0 ? "Zero" : convertUnderThousand(fraction);
        String minorUnit = fraction == 1 ? names.minorSingular() : names.minorPlural();

        String prefix = amount.signum() < 0 ? "Minus " : "";
        return prefix + wholeWords + " " + majorUnit + " and " + minorWords + " " + minorUnit + " Only";
    }

    public static String toArabicWords(BigDecimal amount, String currencyCode) {
        if (amount == null) {
            amount = BigDecimal.ZERO;
        }
        BigDecimal normalized = amount.abs().setScale(2, RoundingMode.HALF_UP);
        long whole = normalized.longValue();
        int fraction = normalized.remainder(BigDecimal.ONE).movePointRight(2).intValue();

        String code = currencyCode != null && !currencyCode.isBlank()
                ? currencyCode.trim().toUpperCase(Locale.ROOT)
                : "SAR";
        ArabicCurrencyNames names = AR_CURRENCIES.getOrDefault(code, new ArabicCurrencyNames(
                new ArabicCurrencyUnit(code, code, code, code, false),
                new ArabicCurrencyUnit("هللة", "هللتان", "هللات", "هللةً", true)
        ));

        String wholePart = formatArabicAmountWithUnit(whole, names.major());
        String minorPart = formatArabicAmountWithUnit(fraction, names.minor());
        String prefix = amount.signum() < 0 ? "ناقص " : "";
        return prefix + wholePart + " و" + minorPart + " فقط لا غير";
    }

    private static String formatArabicAmountWithUnit(long n, ArabicCurrencyUnit unit) {
        if (n == 0) {
            return "صفر " + unit.singular();
        }
        if (n == 1) {
            return unit.singular() + " " + (unit.feminine() ? "واحدة" : "واحد");
        }
        if (n == 2) {
            return unit.dual();
        }
        String words = convertArabicLong(n, unit.feminine());
        int lastTwo = (int) (n % 100);
        String unitLabel;
        if (lastTwo >= 3 && lastTwo <= 10) {
            unitLabel = unit.plural3To10();
        } else if (lastTwo >= 11) {
            unitLabel = unit.singularAccusative();
        } else {
            unitLabel = unit.singular();
        }
        return words + " " + unitLabel;
    }

    private static String convertArabicLong(long n, boolean feminineUnit) {
        String[] scaleSingular = {"", "ألف", "مليون", "مليار", "تريليون"};
        String[] scaleDual = {"", "ألفان", "مليونان", "ملياران", "تريليونان"};
        String[] scalePlural = {"", "آلاف", "ملايين", "مليارات", "تريليونات"};
        String[] scaleAcc = {"", "ألفاً", "مليوناً", "ملياراً", "تريليوناً"};

        StringBuilder sb = new StringBuilder();
        int scaleIdx = 0;
        while (n > 0) {
            int chunk = (int) (n % 1000);
            if (chunk != 0) {
                String part;
                if (scaleIdx == 0) {
                    part = convertArabicUnderThousand(chunk, feminineUnit);
                } else {
                    if (chunk == 1) {
                        part = scaleSingular[scaleIdx];
                    } else if (chunk == 2) {
                        part = scaleDual[scaleIdx];
                    } else if (chunk <= 10) {
                        part = convertArabicUnderThousand(chunk, false) + " " + scalePlural[scaleIdx];
                    } else if (chunk % 100 >= 11) {
                        part = convertArabicUnderThousand(chunk, false) + " " + scaleAcc[scaleIdx];
                    } else {
                        part = convertArabicUnderThousand(chunk, false) + " " + scaleSingular[scaleIdx];
                    }
                }
                if (!sb.isEmpty()) {
                    sb.insert(0, " و");
                }
                sb.insert(0, part);
            }
            n /= 1000;
            scaleIdx++;
        }
        return sb.toString();
    }

    private static String convertArabicUnderThousand(int n, boolean feminineUnit) {
        String[] arHundreds = {"", "مئة", "مئتان", "ثلاثمئة", "أربعمئة", "خمسمئة", "ستمئة", "سبعمئة", "ثمانمئة", "تسعمئة"};
        String[] arTens = {"", "", "عشرون", "ثلاثون", "أربعون", "خمسون", "ستون", "سبعون", "ثمانون", "تسعون"};
        String[] arMascOnes = {"", "واحد", "اثنان", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة", "عشرة"};
        String[] arFemOnes = {"", "واحدة", "اثنتان", "ثلاث", "أربع", "خمس", "ست", "سبع", "ثماني", "تسع", "عشر"};

        StringBuilder sb = new StringBuilder();
        int hundreds = n / 100;
        int rem = n % 100;
        if (hundreds > 0) {
            sb.append(arHundreds[hundreds]);
        }
        if (rem > 0) {
            if (!sb.isEmpty()) {
                sb.append(" و");
            }
            if (rem <= 10) {
                sb.append(feminineUnit ? arFemOnes[rem] : arMascOnes[rem]);
            } else if (rem == 11) {
                sb.append(feminineUnit ? "إحدى عشرة" : "أحد عشر");
            } else if (rem == 12) {
                sb.append(feminineUnit ? "اثنتا عشرة" : "اثنا عشر");
            } else if (rem < 20) {
                int u = rem - 10;
                sb.append(feminineUnit ? arFemOnes[u] + " عشرة" : arMascOnes[u] + " عشر");
            } else {
                int u = rem % 10;
                int t = rem / 10;
                if (u > 0) {
                    sb.append(feminineUnit ? arFemOnes[u] : arMascOnes[u]).append(" و");
                }
                sb.append(arTens[t]);
            }
        }
        return sb.toString();
    }

    private static String convertLong(long n) {
        StringBuilder sb = new StringBuilder();
        int scaleIdx = 0;
        while (n > 0) {
            int chunk = (int) (n % 1000);
            if (chunk != 0) {
                String chunkWords = convertUnderThousand(chunk);
                String scale = SCALES[scaleIdx];
                String part = scale.isEmpty() ? chunkWords : chunkWords + " " + scale;
                if (!sb.isEmpty()) {
                    sb.insert(0, " ");
                }
                sb.insert(0, part);
            }
            n /= 1000;
            scaleIdx++;
        }
        return sb.toString();
    }

    private static String convertUnderThousand(int n) {
        StringBuilder sb = new StringBuilder();
        if (n >= 100) {
            sb.append(UNITS[n / 100]).append(" Hundred");
            n %= 100;
            if (n > 0) {
                sb.append(" ");
            }
        }
        if (n >= 20) {
            sb.append(TENS[n / 10]);
            int rem = n % 10;
            if (rem > 0) {
                sb.append(" ").append(UNITS[rem]);
            }
        } else if (n > 0) {
            sb.append(UNITS[n]);
        }
        return sb.toString();
    }
}

package com.megasoft.aaherdiary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Spoken text -> Description + Amount.
 * The last number said is the amount; every other word is the description.
 *
 *   "राम दिल्ली दूध 500"        -> "राम दिल्ली दूध", 500
 *   "मोहन किराया ढाई हजार"       -> "मोहन किराया", 2500
 *   "Ramesh Delhi 1,500 rupees" -> "Ramesh Delhi", 1500
 */
final class VoiceParser {

    static final class Result {
        String description = "";
        Double amount = null;
    }

    private static final Map<String, Double> SMALL = new HashMap<>();
    private static final Map<String, Integer> MULT = new HashMap<>();
    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "rs", "rupees", "rupee", "rupay", "rupaye", "rupaiya", "rupiya", "inr", "only",
            "रुपये", "रुपए", "रुपया", "रूपये", "रूपए", "रु", "रुपैया", "मात्र", "फक्त",
            "amount", "rakam", "रकम", "राशि"));

    static {
        String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
                "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen",
                "eighteen", "nineteen"};
        for (int i = 0; i < ones.length; i++) SMALL.put(ones[i], (double) i);
        String[] tens = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < tens.length; i++) SMALL.put(tens[i], (double) ((i + 2) * 10));

        // Hindi number words (common ones)
        put(1, "एक"); put(2, "दो"); put(3, "तीन"); put(4, "चार"); put(5, "पांच", "पाँच");
        put(6, "छह", "छः", "छे"); put(7, "सात"); put(8, "आठ"); put(9, "नौ"); put(10, "दस");
        put(11, "ग्यारह"); put(12, "बारह"); put(15, "पंद्रह"); put(20, "बीस"); put(25, "पच्चीस");
        put(30, "तीस"); put(40, "चालीस"); put(50, "पचास"); put(60, "साठ"); put(70, "सत्तर");
        put(75, "पचहत्तर"); put(80, "अस्सी"); put(90, "नब्बे");
        // Marathi
        put(2, "दोन"); put(5, "पाच"); put(6, "सहा"); put(9, "नऊ"); put(10, "दहा"); put(11, "अकरा");
        put(12, "बारा"); put(15, "पंधरा"); put(25, "पंचवीस"); put(40, "चाळीस"); put(50, "पन्नास");
        put(75, "पंच्याहत्तर"); put(80, "ऐंशी"); put(90, "नव्वद");
        put(1.5, "डेढ़", "डेढ", "दीड"); put(2.5, "ढाई", "अडीच"); put(1.25, "सवा", "सव्वा");
        put(0.5, "साढ़े", "साडे", "साढे");

        MULT.put("hundred", 100); MULT.put("sau", 100); MULT.put("सौ", 100);
        MULT.put("thousand", 1000); MULT.put("hazar", 1000); MULT.put("hazaar", 1000);
        MULT.put("हजार", 1000); MULT.put("हज़ार", 1000);
        MULT.put("lakh", 100000); MULT.put("lakhs", 100000); MULT.put("lac", 100000);
        MULT.put("लाख", 100000);
        MULT.put("शंभर", 100); MULT.put("कोटी", 10000000); MULT.put("crore", 10000000); MULT.put("करोड़", 10000000); MULT.put("करोड", 10000000);
    }

    private static final Set<String> HALF = new HashSet<>(Arrays.asList("साढ़े", "साडे", "साढे"));

    private static void put(double v, String... words) {
        for (String w : words) SMALL.put(w, v);
    }

    static Result parse(String raw) {
        Result r = new Result();
        if (raw == null) return r;

        String s = devanagariDigits(raw).replace("₹", " ");
        s = s.replaceAll("(?<=\\d),(?=\\d)", "");                  // 1,500 -> 1500
        s = s.replaceAll("(?i)(\\d)\\s?k\\b", "$1 thousand");        // 5k -> 5 thousand
        s = s.replaceAll("(\\d)(\\p{L})", "$1 $2");                  // 500rs -> 500 rs
        s = s.replaceAll("[^\\p{L}\\p{M}\\p{N}.\\s]", " ");

        List<String> words = new ArrayList<>();   // original spelling
        List<String> low = new ArrayList<>();     // for matching
        for (String tok : s.trim().split("\\s+")) {
            tok = tok.replaceAll("^\\.+|\\.+$", "");
            String l = tok.toLowerCase(Locale.ROOT);
            if (tok.isEmpty() || STOP.contains(l)) continue;
            words.add(tok);
            low.add(l);
        }

        // last run of number words = amount
        int end = -1;
        for (int i = low.size() - 1; i >= 0; i--) {
            if (isNum(low.get(i)) && !HALF.contains(low.get(i))) { end = i; break; }
        }
        if (end >= 0) {
            int start = end;
            while (start - 1 >= 0 && (isNum(low.get(start - 1)) || low.get(start - 1).equals("and"))) start--;
            while (start < end && low.get(start).equals("and")) start++;
            r.amount = toNumber(low.subList(start, end + 1));
            words.subList(start, end + 1).clear();
        }

        String d = String.join(" ", words).trim();
        if (!d.isEmpty()) d = Character.toUpperCase(d.charAt(0)) + d.substring(1);
        r.description = d;
        return r;
    }

    private static boolean isDigits(String s) {
        return s.matches("\\d+(\\.\\d+)?");
    }

    private static boolean isNum(String s) {
        return isDigits(s) || SMALL.containsKey(s) || MULT.containsKey(s);
    }

    static Double toNumber(List<String> toks) {
        double total = 0, current = 0;
        boolean any = false, sadhe = false;
        for (String tok : toks) {
            if (HALF.contains(tok)) { sadhe = true; any = true; continue; }
            if (isDigits(tok)) { current += Double.parseDouble(tok); any = true; }
            else if (SMALL.containsKey(tok)) { current += SMALL.get(tok); any = true; }
            else if (MULT.containsKey(tok)) {
                int m = MULT.get(tok);
                if (current == 0) current = 1;
                if (sadhe) { current += 0.5; sadhe = false; }   // साढ़े तीन हजार = 3500
                if (m == 100) current *= 100;
                else { total += current * m; current = 0; }
                any = true;
            }
        }
        if (sadhe) current += 0.5;
        return any ? total + current : null;
    }

    private static String devanagariDigits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '०' && ch <= '९') b.append((char) ('0' + (ch - '०')));
            else b.append(ch);
        }
        return b.toString();
    }
}

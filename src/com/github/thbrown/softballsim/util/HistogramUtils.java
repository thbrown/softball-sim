package com.github.thbrown.softballsim.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class HistogramUtils {

  private final static String HISTOGRAM_CHAR = "\u2588"; // Unicode block
  private final static int MAX_BAR_LENGTH = 18;

  private static Long getMaxValue(Map<String, Long> map) {
    return Collections.max(map.values());
  }

  private static int getMaxKeyLength(Map<String, Long> map) {
    int longest = 0;
    for (String string : map.keySet()) {
      if (string.length() > longest) {
        longest = string.length();
      }
    }
    return longest;
  }

  private static int normalize(long value, long maxValue, long normalizeTo) {
    double normalizedLong = (double) (value * normalizeTo) / maxValue;
    return (int) Math.round(normalizedLong);
  }

  private static String padString(String stringToPad, int length) {
    return String.format("%-" + length + "s", stringToPad);
  }

  /**
   * Which entry of a runs histogram, see {@link #buildRunsHistogram(Map)}, a lineup's score belongs to
   */
  public static long getRunsHistogramKey(double score) {
    return (long) (score * 10);
  }

  /**
   * Builds a histogram, with headings, of the number of lineups by runs per game
   * 
   * @param histogram - Keys are tenths of a run (e.g. 123 is 12.3 runs), values are lineup counts
   */
  public static String buildRunsHistogram(Map<Long, Long> histogram) {
    final int INDENT = 1;
    Map<String, Long> formattedHistogram = new LinkedHashMap<>();
    List<Long> sortedKeys = new ArrayList<>(histogram.keySet());
    Collections.sort(sortedKeys);
    for (Long key : sortedKeys) {
      String keyString = key.toString();
      formattedHistogram.put(
          keyString.substring(0, keyString.length() - 1) + "." + keyString.substring(keyString.length() - 1),
          histogram.get(key));
    }
    return "Histogram:\n"
        + StringUtils.padLeft("", INDENT) + "Runs | # Lineups | Histogram" + System.lineSeparator()
        + StringUtils.indent(buildHistogram(formattedHistogram, MAX_BAR_LENGTH, HISTOGRAM_CHAR), INDENT);
  }

  public static String buildHistogram(Map<String, Long> map, long normalizeTo, String character) {
    Long maxValue = getMaxValue(map);
    int maxValueStringLength = maxValue.toString().length();
    int maxKeyStringLength = getMaxKeyLength(map);

    StringBuilder sb = new StringBuilder();

    for (Map.Entry<String, Long> entry : map.entrySet()) {
      int normalizedValue = normalize(entry.getValue(), maxValue, normalizeTo);

      sb.append(padString(entry.getKey(), maxKeyStringLength) + " | "
          + padString(entry.getValue().toString(), maxValueStringLength) + " | "
          + character.repeat(normalizedValue) + System.lineSeparator());
    }
    return sb.toString().trim();
  }

}

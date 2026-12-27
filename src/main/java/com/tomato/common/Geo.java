package com.tomato.common;

public final class Geo {
    private Geo() {}

    public record Point(double lat, double lng) {}

    public static double km(double a, double b, double c, double d) {
        double lat = Math.toRadians(c - a), lng = Math.toRadians(d - b);
        double h = Math.pow(Math.sin(lat / 2), 2)
                + Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * Math.pow(Math.sin(lng / 2), 2);
        return 6371 * 2 * Math.asin(Math.sqrt(Math.min(1, h)));
    }

    public static long seconds(double a, double b, double c, double d) {
        return (long) Math.ceil(km(a, b, c, d) * 1.3 / 20 * 3600);
    }
}

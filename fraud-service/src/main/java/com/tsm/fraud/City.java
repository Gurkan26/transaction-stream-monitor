package com.tsm.fraud;

public enum City {
    ISTANBUL(41.01, 28.98), ANKARA(39.93, 32.86), IZMIR(38.42, 27.14), ANTALYA(36.90, 30.70),
    ADANA(37.00, 35.32), TRABZON(41.00, 39.72), DIYARBAKIR(37.91, 40.24), VAN(38.49, 43.38);

    private static final double EARTH_RADIUS_KM = 6371;
    private final double latitude;
    private final double longitude;

    City(double latitude, double longitude) {
        this.latitude = Math.toRadians(latitude);
        this.longitude = Math.toRadians(longitude);
    }

    /** Great-circle distance (haversine). */
    public double distanceKm(City other) {
        double a = Math.pow(Math.sin((other.latitude - latitude) / 2), 2)
                + Math.cos(latitude) * Math.cos(other.latitude)
                * Math.pow(Math.sin((other.longitude - longitude) / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }
}

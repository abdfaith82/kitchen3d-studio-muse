package com.example.core.i18n

import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.RoomStructure

/**
 * Global Studio v2.0 — regional standards.
 *
 * The v1.1 [WorldKitchenStandards] held one worldwide set of numbers
 * (90 cm countertop, 60 cm base depth, 120 cm walkway). Real showrooms
 * differ by region, so each region now carries its own numbers, default
 * language, default unit system and currency. Picking a region in the
 * Global Studio sets the language + units to that region's defaults
 * (the user can still override either one afterwards).
 *
 * Numbers are the common showroom values for the region, not building
 * code: US countertops are usually 36 in (914 mm) and walkways 42–48 in;
 * Gulf / MENA and Europe use 90 cm; Brazil uses metric like Europe.
 */
enum class KitchenRegion(
    val titleAr: String,
    val titleEn: String,
    val defaultLanguage: AppLanguage,
    val defaultUnits: MeasurementUnitSystem,
    val currencyCode: String,
    val currencySymbol: String,
    val countertopHeightMm: Float,
    val baseCabinetDepthMm: Float,
    val upperCabinetDepthMm: Float,
    val minWalkwayMm: Float,
    /**
     * Phase B Slice 5 — reference-city coordinates for the NOAA solar
     * model ([SolarPosition]): picking a region also moves the sun to
     * that region's sky. Time-zone offsets are standard time (no DST
     * correction — Europe/North America run +1h in summer; Amman,
     * São Paulo and Tokyo have no DST, so theirs are exact).
     */
    val latitudeDeg: Float,
    val longitudeDeg: Float,
    val timeZoneOffsetHours: Float
) {
    MENA_GULF(
        titleAr = "الشرق الأوسط والخليج 🇦🇪",
        titleEn = "Middle East & Gulf",
        defaultLanguage = AppLanguage.ARABIC,
        defaultUnits = MeasurementUnitSystem.METRIC,
        currencyCode = "AED", currencySymbol = "د.إ",
        countertopHeightMm = 900f, baseCabinetDepthMm = 600f,
        upperCabinetDepthMm = 350f, minWalkwayMm = 1200f,
        latitudeDeg = 31.95f, longitudeDeg = 35.93f, timeZoneOffsetHours = 3f // Amman
    ),
    EUROPE(
        titleAr = "أوروبا 🇪🇺",
        titleEn = "Europe",
        defaultLanguage = AppLanguage.ENGLISH,
        defaultUnits = MeasurementUnitSystem.METRIC,
        currencyCode = "EUR", currencySymbol = "€",
        countertopHeightMm = 900f, baseCabinetDepthMm = 600f,
        upperCabinetDepthMm = 350f, minWalkwayMm = 1200f,
        latitudeDeg = 52.52f, longitudeDeg = 13.40f, timeZoneOffsetHours = 1f // Berlin
    ),
    NORTH_AMERICA(
        titleAr = "أمريكا الشمالية 🇺🇸",
        titleEn = "North America",
        defaultLanguage = AppLanguage.ENGLISH,
        defaultUnits = MeasurementUnitSystem.IMPERIAL,
        currencyCode = "USD", currencySymbol = "$",
        countertopHeightMm = 914f, baseCabinetDepthMm = 610f,
        upperCabinetDepthMm = 356f, minWalkwayMm = 1067f,
        latitudeDeg = 40.71f, longitudeDeg = -74.01f, timeZoneOffsetHours = -5f // New York
    ),
    BRAZIL_LATAM(
        titleAr = "البرازيل وأمريكا اللاتينية 🇧🇷",
        titleEn = "Brazil & Latin America",
        defaultLanguage = AppLanguage.PORTUGUESE,
        defaultUnits = MeasurementUnitSystem.METRIC,
        currencyCode = "BRL", currencySymbol = "R$",
        countertopHeightMm = 900f, baseCabinetDepthMm = 600f,
        upperCabinetDepthMm = 350f, minWalkwayMm = 1200f,
        latitudeDeg = -23.55f, longitudeDeg = -46.63f, timeZoneOffsetHours = -3f // São Paulo
    ),
    EAST_ASIA(
        titleAr = "شرق آسيا 🇯🇵",
        titleEn = "East Asia",
        defaultLanguage = AppLanguage.JAPANESE,
        defaultUnits = MeasurementUnitSystem.METRIC,
        currencyCode = "JPY", currencySymbol = "¥",
        countertopHeightMm = 850f, baseCabinetDepthMm = 600f,
        upperCabinetDepthMm = 350f, minWalkwayMm = 1100f,
        latitudeDeg = 35.68f, longitudeDeg = 139.69f, timeZoneOffsetHours = 9f // Tokyo
    );

    /**
     * Phase D Slice 4 — new projects adopt the active region's countertop
     * height: keeps the room's dimensions/walls/finishes and only stamps
     * this region's [countertopHeightMm] onto it. Used by
     * `createNewBlankProject` so a blank project never silently keeps a
     * previous region's standard.
     */
    fun applyToRoom(room: RoomStructure): RoomStructure =
        room.copy(countertopHeightMm = countertopHeightMm)

    /** Phase D Slice 4 — a fresh default room carrying this region's countertop height. */
    fun newProjectRoom(): RoomStructure =
        RoomStructure(countertopHeightMm = countertopHeightMm)

    fun standardsSummaryAr(): String =
        "سطح العمل ${countertopHeightMm.toInt()} مم • عمق سفلي ${baseCabinetDepthMm.toInt()} مم • " +
            "عمق علوي ${upperCabinetDepthMm.toInt()} مم • ممر ${minWalkwayMm.toInt()} مم • $currencyCode ($currencySymbol)"

    fun standardsSummaryEn(): String =
        "Countertop ${countertopHeightMm.toInt()} mm • base ${baseCabinetDepthMm.toInt()} mm • " +
            "upper ${upperCabinetDepthMm.toInt()} mm • walkway ${minWalkwayMm.toInt()} mm • $currencyCode ($currencySymbol)"
}

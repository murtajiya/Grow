import { createRequire } from "node:module";
const require = createRequire(import.meta.url);
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

const recentTimestamp = (offsetMs = 1000) => new Date(Date.now() - offsetMs);
const futureTimestamp = () => new Date(Date.now() + 60_000);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validConditionConfig() {
  return {
    isCustomized: true,
    marketCapEnabled: true,
    marketCapJoin: "AND",
    volumeEnabled: true,
    volumeJoin: "AND",
    volumeRules: [
      {
        id: "vol_1d",
        metric: "TWO_X_1D_AGO",
        timeframe: "D1",
        joinOperator: "OR",
        enabled: true,
      },
    ],
    technicalScoreEnabled: true,
    technicalScoreJoin: "AND",
    technicalScoreRules: [
      {
        id: "ts_1",
        timeframe: "M15",
        ratings: ["BUY", "STRONG_BUY", "NEUTRAL"],
        minScore: 60,
        joinOperator: "OR",
      },
    ],
    fundamentalScoreEnabled: true,
    fundamentalScoreJoin: "AND",
    fundamentalTiers: ["ABOVE_AVERAGE", "GOOD", "VERY_GOOD", "EXCELLENT"],
    fundamentalInnerJoin: "OR",
    downFrom52WHighEnabled: false,
    downFrom52WHighTimeframe: "D1",
    downFrom52WHighJoin: "AND",
    upFrom52WLowEnabled: false,
    upFrom52WLowTimeframe: "D1",
    upFrom52WLowJoin: "AND",
    priceVsMaEnabled: true,
    priceVsMaJoin: "AND",
    priceVsMaMatchMode: "ANY",
    priceVsMaMinMatchCount: 1,
    priceVsMaRules: [
      {
        id: "pma_1",
        timeframe: "D1",
        maType: "EMA",
        periods: ["P5", "P10", "P20"],
        innerJoin: "AND",
        joinOperator: "AND",
        matchMode: "AT_LEAST_N",
        minMatchCount: 2,
      },
    ],
    maCrossEnabled: true,
    maCrossJoin: "AND",
    maCrossMatchMode: "AT_LEAST_N",
    maCrossMinMatchCount: 2,
    maCrossRules: [
      {
        id: "mac_1",
        timeframe: "M15",
        maType: "EMA",
        pairs: ["P5_GT_10", "P10_GT_20"],
        innerJoin: "AND",
        joinOperator: "OR",
        matchMode: "ANY",
        minMatchCount: 1,
      },
    ],
    overallMatchMode: "AT_LEAST_N",
    overallMinMatchCount: 2,
    marketCapMin: "ABOVE_1000_CR",
    marketCapCategories: ["LARGE", "MID"],
    volumeSurgeFilters: ["SURGE_50", "SURGE_100", "SURGE_200"],
    volumeSurgeMatchMode: "AT_LEAST_N",
    volumeSurgeMinMatchCount: 2,
    volumeRulesMatchMode: "ANY",
    volumeRulesMinMatchCount: 1,
    technicalScoreMatchMode: "ANY",
    technicalScoreMinMatchCount: 1,
    fundamentalMatchMode: "ANY",
    fundamentalMinMatchCount: 1,
    priceRangeEnabled: true,
    priceRangeJoin: "AND",
    priceRanges: ["FROM_100_TO_500", "FROM_500_TO_1500"],
    priceRangeMin: 100.0,
    priceRangeMax: 1500.0,
    sectorEnabled: true,
    sectorJoin: "OR",
    sectors: ["IT", "Banking"],
    rsiEnabled: true,
    rsiJoin: "AND",
    rsiTimeframe: "M15",
    rsiZones: ["BULLISH", "NEUTRAL"],
    macdEnabled: true,
    macdJoin: "AND",
    macdTimeframe: "M15",
    macdFilters: ["BULLISH"],
    changePercentEnabled: true,
    changePercentJoin: "OR",
    changeFilters: ["UP_2_PLUS", "POSITIVE"],
    priceIndicatorsEnabled: true,
    priceIndicatorsJoin: "AND",
    priceIndicatorsMatchMode: "AT_LEAST_N",
    priceIndicatorsMinMatchCount: 2,
    priceIndicatorsIncludeIncomplete: false,
    priceIndicatorRules: [
      {
        id: "pi_1",
        left: { source: "CLOSE", timeframe: "M10", period: 1, lookback: "CURRENT", rangeMode: "SINGLE", rangeLength: 20 },
        operator: "GREATER_THAN",
        right: { source: "VWAP", timeframe: "M10", period: 1, lookback: "CURRENT", rangeMode: "SINGLE", rangeLength: 20 },
        joinOperator: "AND",
        enabled: true,
      },
      {
        id: "pi_2",
        left: { source: "HLC3", timeframe: "M15", period: 1, lookback: "CURRENT", candleOffset: 0, rangeMode: "SINGLE", rangeLength: 20 },
        operator: "CROSSES_ABOVE",
        right: { source: "OHLC4", timeframe: "M15", period: 20, lookback: "CURRENT", candleOffset: 1, rangeMode: "MAX_N", rangeLength: 20 },
        useIncompleteCandle: true,
        joinOperator: "OR",
        enabled: true,
      },
    ],
    fundamentalGrowthRules: [
      {
        id: "fg_1",
        metric: "QOQ",
        minGrowthPercent: 10.0,
        maxGrowthPercent: 100.0,
        operator: "GREATER_THAN",
        enabled: true,
      },
    ],
    fundamentalGrowthMatchMode: "AT_LEAST_N",
    fundamentalGrowthMinMatchCount: 2,
    marketCapRules: [
      {
        id: "mcap_1",
        operator: "BETWEEN",
        minCr: 1000.0,
        maxCr: 50000.0,
        joinOperator: "AND",
        enabled: true,
      },
    ],
    marketCapMatchMode: "AT_LEAST_N",
    marketCapMinMatchCount: 1,
    downFrom52WHighRules: [
      {
        id: "h52_1",
        timeframe: "D1",
        operator: "GREATER_THAN",
        thresholdPercent: 5.0,
        maxThresholdPercent: 20.0,
        joinOperator: "AND",
        enabled: true,
      },
    ],
    downFrom52WHighMatchMode: "AT_LEAST_N",
    downFrom52WHighMinMatchCount: 1,
    upFrom52WLowRules: [
      {
        id: "l52_1",
        timeframe: "D1",
        operator: "GREATER_THAN",
        thresholdPercent: 15.0,
        maxThresholdPercent: 60.0,
        joinOperator: "AND",
        enabled: true,
      },
    ],
    upFrom52WLowMatchMode: "AT_LEAST_N",
    upFrom52WLowMinMatchCount: 1,
    shareholdingPdfEnabled: true,
    shareholdingPdfJoin: "AND",
    shareholdingPdfOperator: "GREATER_THAN_OR_EQUAL",
    shareholdingPdfThresholdPct: 0.5,
    shareholdingQoqMatchMode: "AT_LEAST_N",
    shareholdingQoqMinMatchCount: 2,
    shareholdingQoqRules: [
      { id: "sh_fii_qoq", metric: "FII_QOQ", operator: "GREATER_THAN", thresholdPct: 0.0, enabled: true },
      { id: "sh_pdf_f_pct", metric: "PDF_F_PCT", operator: "GREATER_THAN_OR_EQUAL", thresholdPct: 0.5, enabled: true },
    ],
    returnPeriodEnabled: true,
    returnPeriodJoin: "AND",
    returnPeriodMatchMode: "AT_LEAST_N",
    returnPeriodMinMatchCount: 1,
    returnPeriodRules: [
      { id: "ret_1m", period: "M1", operator: "GREATER_THAN", thresholdPercent: 5.0, enabled: true },
    ],
    marginScoreEnabled: true,
    marginScoreJoin: "AND",
    marginScoreMatchMode: "AT_LEAST_N",
    marginScoreMinMatchCount: 2,
    marginScoreRules: [
      { id: "ms_score", metric: "MARGIN_SCORE", operator: "GREATER_THAN", threshold: 60.0, enabled: true },
      { id: "ms_ebitda", metric: "EBITDA_PCT", operator: "GREATER_THAN", threshold: 18.0, enabled: true },
    ],
    volumeSmaEnabled: true,
    volumeSmaJoin: "AND",
    volumeSmaMatchMode: "ALL",
    volumeSmaMinMatchCount: 1,
    volumeSmaRules: [
      { id: "vol_sma_1", timeframe: "D1", smaPeriod: 20, operator: "GREATER_THAN", thresholdVolume: 50000.0, joinOperator: "AND", enabled: true },
    ],
    groupJoinMode: "AND",
    filterGroups: [
      { groupId: "grp_1", title: "Base Mandatory Filter", matchMode: "ALL", minPassN: 1, conditionsJson: "[]" },
    ],
  };
}

function validScreenerPayload(userId, overrides = {}) {
  return {
    userId,
    name: "Momentum Scanner",
    isBuiltIn: false,
    screenerTab: "INTRADAY",
    timeframe: "M5",
    conditionLogic: "OR",
    conditionMatchMode: "AT_LEAST_N",
    minMatchCount: 2,
    marketCapMin: "ABOVE_1000_CR",
    selectedPresets: ["TOP_GAINERS"],
    selectedCaps: ["LARGE"],
    selectedSectors: ["IT"],
    selectedPriceRanges: ["FROM_100_TO_500"],
    selectedRsiZones: [],
    selectedMacdFilters: [],
    selectedChanges: [],
    selectedVolWeekAvgs: [],
    selected52WHighs: [],
    selected52WLows: [],
    selectedTsRatings: ["STRONG_BUY", "BUY"],
    selectedFsRatings: [],
    sortOption: "CHANGE_DESC",
    conditionConfig: validConditionConfig(),
    createdAtMillis: 1700000000000,
    createdAt: recentTimestamp(5000),
    updatedAt: recentTimestamp(2000),
    ...overrides,
  };
}

function validUserProfilePayload(userId, overrides = {}) {
  return {
    userId,
    email: "alice@example.com",
    displayName: "Alice Trader",
    selectedDashboardId: "488230",
    refreshIntervalSec: 30,
    defaultScreenerId: "scr_default_1",
    createdAt: recentTimestamp(5000),
    updatedAt: recentTimestamp(2000),
    ...overrides,
  };
}

function validChartinkWatchlistPayload(userId, overrides = {}) {
  return {
    userId,
    symbol: "RELIANCE",
    companyName: "Reliance Industries Ltd",
    exchange: "NSE",
    notes: "Above VWAP breakout watch",
    alertTargetPrice: 1350.5,
    createdAt: recentTimestamp(5000),
    updatedAt: recentTimestamp(2000),
    ...overrides,
  };
}

function validCustomScannerPayload(userId, overrides = {}) {
  return {
    userId,
    scannerId: "scan_vwap_1",
    title: "VWAP Breakout",
    description: "Stocks crossing session VWAP",
    chartinkQuery: "( {cash} ( latest close > latest vwap ) )",
    timeframe: "10 min",
    category: "Custom Pro",
    isPinned: true,
    isCustomized: true,
    isDefault: false,
    matchAll: true,
    optionalColumns: ["volume", "sector"],
    versionHistoryJson: "[]",
    createdAt: recentTimestamp(5000),
    updatedAt: recentTimestamp(2000),
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read or write any user collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.collection("users").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sync_state").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("screeners").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("portfolio").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("chartink_watchlist").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("custom_scanners").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: recentTimestamp(),
    })
  );
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data across all collections", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validUserProfilePayload(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: recentTimestamp(5000),
    });
    await db.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").set(
      validScreenerPayload(ALICE_UID)
    );
    await db.collection("users").doc(ALICE_UID).collection("chartink_watchlist").doc("RELIANCE").set(
      validChartinkWatchlistPayload(ALICE_UID)
    );
    await db.collection("users").doc(ALICE_UID).collection("custom_scanners").doc("scan_vwap_1").set(
      validCustomScannerPayload(ALICE_UID)
    );
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertFails(bobDb.collection("users").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked", updatedAt: recentTimestamp() }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chartink_watchlist").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("custom_scanners").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("TCS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "TCS.NS",
      createdAt: recentTimestamp(),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("custom_scanners").doc("scan_vwap_1").delete());
});

test("Owner user profile (/users/{userId}): create, partial update, immutable guards, and no collection listing", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);

  // Cannot list all users
  await assertFails(aliceDb.collection("users").get());

  // Valid create
  await assertSucceeds(userRef.set(validUserProfilePayload(ALICE_UID)));

  // Valid partial update
  await assertSucceeds(
    userRef.update({
      selectedDashboardId: "999111",
      refreshIntervalSec: 60,
      updatedAt: recentTimestamp(500),
    })
  );

  // Tampering with immutable userId or createdAt must fail
  await assertFails(userRef.update({ userId: BOB_UID, updatedAt: recentTimestamp() }));
  await assertFails(userRef.update({ createdAt: recentTimestamp(100), updatedAt: recentTimestamp() }));

  // Invalid refreshIntervalSec or future updatedAt must fail
  await assertFails(userRef.update({ refreshIntervalSec: 1, updatedAt: recentTimestamp() }));
  await assertFails(userRef.update({ updatedAt: futureTimestamp() }));
});

test("Owner sync_state: Alice can create and update sync_state while preserving createdAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileRef = aliceDb.collection("users").doc(ALICE_UID).collection("sync_state").doc("profile");

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(2000),
    })
  );

  const snap = await assertSucceeds(profileRef.get());
  const originalCreatedAt = snap.data().createdAt;

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: originalCreatedAt,
      updatedAt: recentTimestamp(500),
    })
  );

  // Tampering with createdAt must fail
  await assertFails(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: recentTimestamp(9000),
      updatedAt: recentTimestamp(500),
    })
  );
});

test("Owner watchlist: ordered query, add, partial update, remove, and validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const watchlistCol = aliceDb.collection("users").doc(ALICE_UID).collection("watchlist");

  await assertSucceeds(
    watchlistCol.doc("M_AMP_M_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "M&M.NS",
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(2000),
    })
  );

  await assertSucceeds(
    watchlistCol.doc("ITCHOTELS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "ITCHOTELS.NS",
      createdAt: recentTimestamp(4000),
      updatedAt: recentTimestamp(2000),
    })
  );

  // Partial update preserving immutable createdAt & userId must succeed
  await assertSucceeds(
    watchlistCol.doc("M_AMP_M_DOT_NS").update({
      symbol: "M&M.NS",
      updatedAt: recentTimestamp(500),
    })
  );

  // Ordered paginated query mirrors Kotlin repository
  await assertSucceeds(watchlistCol.orderBy("createdAt", "desc").limit(100).get());

  // Overwriting createdAt on an existing watchlist item must fail
  await assertFails(
    watchlistCol.doc("M_AMP_M_DOT_NS").update({
      symbol: "M&M.NS",
      createdAt: recentTimestamp(9000),
      updatedAt: recentTimestamp(500),
    })
  );

  // Invalid doc ID characters (raw '.') must be rejected
  await assertFails(
    watchlistCol.doc("RELIANCE.NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: recentTimestamp(),
    })
  );

  // Ghost fields must be rejected
  await assertFails(
    watchlistCol.doc("TCS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "TCS.NS",
      extraAdmin: true,
      createdAt: recentTimestamp(),
    })
  );

  await assertSucceeds(watchlistCol.doc("M_AMP_M_DOT_NS").delete());
});

test("Owner chartink_watchlist: create, update, filtered exchange query, and validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("chartink_watchlist");

  await assertSucceeds(col.doc("RELIANCE").set(validChartinkWatchlistPayload(ALICE_UID)));

  // Partial update
  await assertSucceeds(
    col.doc("RELIANCE").update({
      notes: "Strong closing above 20 EMA",
      alertTargetPrice: 1400,
      updatedAt: recentTimestamp(500),
    })
  );

  // Composite-indexed exchange query + ordered listing
  await assertSucceeds(col.where("exchange", "==", "NSE").orderBy("symbol", "asc").limit(50).get());
  await assertSucceeds(col.orderBy("createdAt", "desc").limit(50).get());

  // Negative alert price & ghost field must fail
  await assertFails(col.doc("INFY").set(validChartinkWatchlistPayload(ALICE_UID, { symbol: "INFY", alertTargetPrice: -10 })));
  await assertFails(col.doc("TCS").set({ ...validChartinkWatchlistPayload(ALICE_UID, { symbol: "TCS" }), hack: true }));
  await assertFails(col.doc("RELIANCE").update({ createdAt: recentTimestamp(9000), updatedAt: recentTimestamp() }));

  await assertSucceeds(col.doc("RELIANCE").delete());
});

test("Owner custom_scanners: create, update, pinned/category queries, and bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("custom_scanners");

  await assertSucceeds(col.doc("scan_vwap_1").set(validCustomScannerPayload(ALICE_UID)));

  await assertSucceeds(
    col.doc("scan_vwap_1").update({
      title: "VWAP Breakout Pro",
      isPinned: false,
      updatedAt: recentTimestamp(500),
    })
  );

  // Composite-indexed queries & ordered pagination
  await assertSucceeds(col.where("isPinned", "==", true).orderBy("updatedAt", "desc").limit(50).get());
  await assertSucceeds(col.where("category", "==", "Custom Pro").orderBy("updatedAt", "desc").limit(25).get());
  await assertSucceeds(col.orderBy("updatedAt", "desc").limit(25).get());

  // Oversized optionalColumns (>20) and immutable userId tampering must fail
  await assertFails(
    col.doc("scan_bad_cols").set(
      validCustomScannerPayload(ALICE_UID, {
        optionalColumns: Array.from({ length: 21 }, (_, i) => `c${i}`),
      })
    )
  );
  await assertFails(col.doc("scan_vwap_1").update({ userId: BOB_UID, updatedAt: recentTimestamp() }));

  await assertSucceeds(col.doc("scan_vwap_1").delete());
});

test("Owner screeners: M10 timeframe parity, composite-indexed queries, and schema validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const screenersCol = aliceDb.collection("users").doc(ALICE_UID).collection("screeners");

  await assertSucceeds(
    screenersCol.doc("builtin_intraday").set(
      validScreenerPayload(ALICE_UID, {
        name: "Intraday",
        isBuiltIn: true,
        screenerTab: "INTRADAY",
      })
    )
  );

  // M10 timeframe parity test (top-level & conditionConfig)
  const m10Cfg = validConditionConfig();
  m10Cfg.rsiTimeframe = "M10";
  m10Cfg.macdTimeframe = "M10";
  await assertSucceeds(
    screenersCol.doc("scr_custom_m10").set(
      validScreenerPayload(ALICE_UID, {
        name: "10m VWAP Momentum",
        timeframe: "M10",
        conditionConfig: m10Cfg,
      })
    )
  );

  const snap = await assertSucceeds(screenersCol.doc("scr_custom_m10").get());
  const originalCreatedAt = snap.data().createdAt;

  // Valid update preserving createdAt
  await assertSucceeds(
    screenersCol.doc("scr_custom_m10").set({
      ...validScreenerPayload(ALICE_UID, { name: "Updated 10m Scanner", timeframe: "M10", conditionConfig: m10Cfg }),
      createdAt: originalCreatedAt,
      updatedAt: recentTimestamp(500),
    })
  );

  // Composite-indexed queries used by CloudSyncRepository
  await assertSucceeds(
    screenersCol.orderBy("isBuiltIn", "asc").orderBy("createdAtMillis", "asc").limit(100).get()
  );
  await assertSucceeds(
    screenersCol.where("isBuiltIn", "==", false).orderBy("createdAtMillis", "asc").limit(50).get()
  );

  // Spoofed userId must fail
  await assertFails(
    screenersCol.doc("scr_spoof").set(validScreenerPayload(BOB_UID))
  );

  // Oversized arrays (> limit) must fail
  await assertFails(
    screenersCol.doc("scr_too_many_presets").set(
      validScreenerPayload(ALICE_UID, {
        selectedPresets: Array.from({ length: 31 }, (_, i) => `P_${i}`),
      })
    )
  );

  // Invalid conditionConfig timeframe must fail
  const badCfg = validConditionConfig();
  badCfg.downFrom52WHighTimeframe = "BAD_TF";
  await assertFails(
    screenersCol.doc("scr_bad_cfg").set(validScreenerPayload(ALICE_UID, { conditionConfig: badCfg }))
  );

  // Invalid overallMatchMode and minMatchCount must fail
  const badMatchCfg = validConditionConfig();
  badMatchCfg.overallMatchMode = "XOR";
  await assertFails(
    screenersCol.doc("scr_bad_match_mode").set(validScreenerPayload(ALICE_UID, { conditionConfig: badMatchCfg }))
  );

  const badMinMatchCfg = validConditionConfig();
  badMinMatchCfg.overallMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_min_match").set(validScreenerPayload(ALICE_UID, { conditionConfig: badMinMatchCfg }))
  );

  // Unexpected ghost field inside conditionConfig must fail
  const ghostCfg = validConditionConfig();
  ghostCfg.unexpectedExtraField = true;
  await assertFails(
    screenersCol.doc("scr_ghost_cfg").set(validScreenerPayload(ALICE_UID, { conditionConfig: ghostCfg }))
  );

  await assertSucceeds(screenersCol.doc("scr_custom_m10").delete());
});

test("Portfolio: owner can create, update, ordered list, and delete; invalid creates & cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const portfolioCol = aliceDb.collection("users").doc(ALICE_UID).collection("portfolio");

  await assertSucceeds(
    portfolioCol.doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      quantity: 10,
      avgBuyPrice: 1280.5,
      addedAtMillis: 1700000000000,
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(2000),
    })
  );

  // Ordered paginated query mirrors Portfolio sync
  await assertSucceeds(portfolioCol.orderBy("addedAtMillis", "desc").limit(100).get());

  // Missing required field on create must fail
  await assertFails(
    portfolioCol.doc("MISSING_QTY").set({
      userId: ALICE_UID,
      symbol: "INFY.NS",
      avgBuyPrice: 1500.0,
      addedAtMillis: 1700000000000,
      createdAt: recentTimestamp(),
    })
  );

  // Negative quantity must fail
  await assertFails(
    portfolioCol.doc("TCS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "TCS.NS",
      quantity: -5,
      avgBuyPrice: 3900.0,
      addedAtMillis: 1700000000000,
      createdAt: recentTimestamp(),
    })
  );

  // Ghost field must fail
  await assertFails(
    portfolioCol.doc("INFY_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "INFY.NS",
      quantity: 2,
      avgBuyPrice: 1500.0,
      addedAtMillis: 1700000000000,
      extraField: "bad",
      createdAt: recentTimestamp(),
    })
  );

  const snap = await assertSucceeds(portfolioCol.doc("RELIANCE_DOT_NS").get());
  const originalCreatedAt = snap.data().createdAt;

  // Update preserving createdAt succeeds
  await assertSucceeds(
    portfolioCol.doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      quantity: 15,
      avgBuyPrice: 1300.0,
      addedAtMillis: 1700000000000,
      createdAt: originalCreatedAt,
      updatedAt: recentTimestamp(500),
    })
  );

  // Cross-user Bob cannot read or delete Alice's portfolio
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("portfolio").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("portfolio").doc("RELIANCE_DOT_NS").delete());

  await assertSucceeds(portfolioCol.doc("RELIANCE_DOT_NS").delete());
});

test("Owner tabs, meta/syncState, and alerts: merge updates preserve createdAt and isolate cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // 1. users/{uid}/tabs/{tabId}
  const tabRef = aliceDb.collection("users").doc(ALICE_UID).collection("tabs").doc("intraday");
  await assertSucceeds(
    tabRef.set(
      validScreenerPayload(ALICE_UID, {
        name: "Intraday",
        isBuiltIn: true,
        screenerTab: "INTRADAY",
        timeframe: "M5",
      })
    )
  );
  // Device B merge-update omitting createdAt preserves existing createdAt and updates per-tab timeframe
  await assertSucceeds(
    tabRef.set(
      { timeframe: "M15", updatedAt: recentTimestamp(200) },
      { merge: true }
    )
  );
  const tabSnap = await assertSucceeds(tabRef.get());
  if (tabSnap.data().timeframe !== "M15") {
    throw new Error("Expected merged tab timeframe to be M15");
  }
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tabs").doc("intraday").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tabs").doc("intraday").get());

  // 2. users/{uid}/meta/syncState
  const metaRef = aliceDb.collection("users").doc(ALICE_UID).collection("meta").doc("syncState");
  await assertSucceeds(
    metaRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(1000),
    })
  );
  await assertSucceeds(
    metaRef.set({ seededFromLocal: true, updatedAt: recentTimestamp(200) }, { merge: true })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("meta").doc("syncState").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("meta").doc("syncState").get());

  // 3. users/{uid}/alerts/{alertId}
  const alertRef = aliceDb.collection("users").doc(ALICE_UID).collection("alerts").doc("alert_infy_1");
  await assertSucceeds(
    alertRef.set({
      userId: ALICE_UID,
      alertId: "alert_infy_1",
      symbol: "INFY.NS",
      ticker: "INFY",
      companyName: "Infosys",
      targetPrice: 1650.0,
      alertType: "SELL",
      isEnabled: true,
      isTriggered: false,
      createdAtMillis: 1700000000000,
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(1000),
    })
  );
  await assertSucceeds(
    alertRef.set({ isEnabled: false, updatedAt: recentTimestamp(200) }, { merge: true })
  );
  await assertFails(
    alertRef.set({ alertType: "INVALID", updatedAt: recentTimestamp(100) }, { merge: true })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("alerts").doc("alert_infy_1").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("alerts").doc("alert_infy_1").get());

  await assertSucceeds(tabRef.delete());
  await assertSucceeds(alertRef.delete());
});

test("Screeners and tabs validate alertEnabled, basePoolMode, isSystemMaster, and canDelete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const scrRef = aliceDb.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_quality_flags");
  const tabRef = aliceDb.collection("users").doc(ALICE_UID).collection("tabs").doc("mtf_most_traded");

  // Valid custom screener with Master Quality base pool and alertEnabled
  await assertSucceeds(
    scrRef.set(
      validScreenerPayload(ALICE_UID, {
        isSystemMaster: false,
        canDelete: true,
        basePoolMode: "MASTER_QUALITY",
        alertEnabled: true,
      })
    )
  );
  // Valid merge update turning alertEnabled OFF
  await assertSucceeds(
    scrRef.set({ alertEnabled: false, updatedAt: recentTimestamp(200) }, { merge: true })
  );
  // Reject invalid basePoolMode enum
  await assertFails(
    scrRef.set({ basePoolMode: "INVALID_POOL", updatedAt: recentTimestamp(100) }, { merge: true })
  );
  // Reject non-boolean alertEnabled
  await assertFails(
    scrRef.set({ alertEnabled: "yes", updatedAt: recentTimestamp(100) }, { merge: true })
  );
  // Reject non-boolean isSystemMaster / canDelete
  await assertFails(
    scrRef.set({ isSystemMaster: "true", updatedAt: recentTimestamp(100) }, { merge: true })
  );
  await assertFails(
    scrRef.set({ canDelete: 1, updatedAt: recentTimestamp(100) }, { merge: true })
  );

  // Valid built-in tab with FULL_UNIVERSE and alertEnabled
  await assertSucceeds(
    tabRef.set(
      validScreenerPayload(ALICE_UID, {
        name: "MTF Most Traded",
        isBuiltIn: true,
        screenerTab: "MTF_MOST_TRADED",
        basePoolMode: "FULL_UNIVERSE",
        alertEnabled: true,
      })
    )
  );
  await assertSucceeds(
    tabRef.set({ basePoolMode: "MASTER_QUALITY", alertEnabled: false, updatedAt: recentTimestamp(150) }, { merge: true })
  );
  await assertFails(
    tabRef.set({ basePoolMode: "BAD_VALUE", updatedAt: recentTimestamp(100) }, { merge: true })
  );

  await assertSucceeds(scrRef.delete());
  await assertSucceeds(tabRef.delete());
});

test("Alert history: owner deduplicated upsert, mark read, bounds checks, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const key = "builtin_intraday__RELIANCE_NS";
  const histRef = aliceDb.collection("users").doc(ALICE_UID).collection("alert_history").doc(key);

  await assertSucceeds(
    histRef.set({
      userId: ALICE_UID,
      alertKey: key,
      symbol: "RELIANCE.NS",
      ticker: "RELIANCE",
      companyName: "Reliance Industries",
      exchange: "NSE",
      screenerId: "builtin_intraday",
      screenerName: "Intraday",
      lastHitTimestamp: 1700000100000,
      hitCount: 1,
      price: 2950.5,
      changePct: 2.35,
      isRead: false,
      createdAt: recentTimestamp(5000),
      updatedAt: recentTimestamp(1000),
    })
  );

  // Re-hit merge update preserves createdAt and bumps hitCount/timestamp/price
  await assertSucceeds(
    histRef.set(
      {
        lastHitTimestamp: 1700000900000,
        hitCount: 2,
        price: 2975.0,
        changePct: 3.1,
        isRead: false,
        updatedAt: recentTimestamp(500),
      },
      { merge: true }
    )
  );

  // Mark read merge update
  await assertSucceeds(
    histRef.set({ isRead: true, updatedAt: recentTimestamp(200) }, { merge: true })
  );

  // Invalid hitCount (< 1) or negative price denied
  await assertFails(
    histRef.set({ hitCount: 0, updatedAt: recentTimestamp(100) }, { merge: true })
  );
  await assertFails(
    histRef.set({ price: -1, updatedAt: recentTimestamp(100) }, { merge: true })
  );

  // Cross-user and unauthenticated denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("alert_history").doc(key).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("alert_history").doc(key).get());

  await assertSucceeds(histRef.delete());
});

test("Screeners and tabs allow rootNodeJson, groupJoinMode, and deletion tombstones", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const scrCol = aliceDb.collection("users").doc(ALICE_UID).collection("screeners");

  // Full screener payload with canonical AST rootNodeJson and groupJoinMode
  await assertSucceeds(
    scrCol.doc("scr_ast_sync").set(
      validScreenerPayload(ALICE_UID, {
        rootNodeJson: JSON.stringify({ id: "root", matchMode: "ALL", children: [] }),
        groupJoinMode: "AND",
        deletedAtMillis: 0,
      })
    )
  );

  // Valid tombstone creation when doc does not yet exist on server
  await assertSucceeds(
    scrCol.doc("scr_deleted_offline").set({
      userId: ALICE_UID,
      id: "scr_deleted_offline",
      isBuiltIn: false,
      screenerTab: "INTRADAY",
      isDeleted: true,
      deletedAtMillis: 1700000500000,
      deletedAt: recentTimestamp(1000),
      updatedAtMillis: 1700000500000,
      createdAt: recentTimestamp(1000),
      updatedAt: recentTimestamp(1000),
    })
  );

  // Valid tombstone merge-update on existing screener
  await assertSucceeds(
    scrCol.doc("scr_ast_sync").set(
      {
        isDeleted: true,
        deletedAtMillis: 1700000600000,
        deletedAt: recentTimestamp(500),
        updatedAtMillis: 1700000600000,
        updatedAt: recentTimestamp(500),
      },
      { merge: true }
    )
  );

  // Invalid top-level groupJoinMode rejected
  await assertFails(
    scrCol.doc("scr_ast_sync").set(
      { groupJoinMode: "XOR", updatedAt: recentTimestamp(200) },
      { merge: true }
    )
  );

  // Master Quality Screener payload with nested conditionConfig.groupJoinMode must succeed
  const mqCfg = validConditionConfig();
  mqCfg.groupJoinMode = "AND";
  await assertSucceeds(
    scrCol.doc("system_master_quality_screener").set(
      validScreenerPayload(ALICE_UID, {
        id: "system_master_quality_screener",
        name: "Master Quality Screener",
        isBuiltIn: false,
        screenerTab: "INTRADAY",
        timeframe: "D1",
        conditionLogic: "AND",
        conditionMatchMode: "ALL",
        minMatchCount: 1,
        marketCapMin: "ALL",
        sortOption: "FUND_SCORE_DESC",
        conditionConfig: mqCfg,
        groupJoinMode: "AND",
        sortOrder: 9999,
        isDeleted: false,
        isSystemMaster: true,
        canDelete: false,
        basePool: "FULL_UNIVERSE",
        basePoolMode: "FULL_UNIVERSE",
        alertEnabled: false,
        deletedAtMillis: 0,
      })
    )
  );

  // Invalid nested conditionConfig.groupJoinMode must fail
  const badJoinCfg = validConditionConfig();
  badJoinCfg.groupJoinMode = "XOR";
  await assertFails(
    scrCol.doc("scr_bad_nested_join").set(
      validScreenerPayload(ALICE_UID, { conditionConfig: badJoinCfg })
    )
  );

  // Negative deletedAtMillis rejected
  await assertFails(
    scrCol.doc("scr_ast_sync").set(
      { deletedAtMillis: -1, updatedAt: recentTimestamp(200) },
      { merge: true }
    )
  );

  await assertSucceeds(scrCol.doc("scr_ast_sync").delete());
  await assertSucceeds(scrCol.doc("scr_deleted_offline").delete());
  await assertSucceeds(scrCol.doc("system_master_quality_screener").delete());
});

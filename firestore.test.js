import { createRequire } from "node:module";
const require = createRequire(import.meta.url);
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const path = require("node:path");

const rulesUnitDir = path.dirname(require.resolve("@firebase/rules-unit-testing"));
const firebaseCompat = require(require.resolve("firebase/compat/app", { paths: [rulesUnitDir] }));
require(require.resolve("firebase/compat/firestore", { paths: [rulesUnitDir] }));

const serverTimestampFor = () => firebaseCompat.firestore.FieldValue.serverTimestamp();
const timestampFromMillis = (_db, ms) => firebaseCompat.firestore.Timestamp.fromMillis(ms);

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
        left: { source: "CLOSE", timeframe: "D1", period: 1, lookback: "CURRENT" },
        operator: "GREATER_THAN",
        right: { source: "HL2", timeframe: "D1", period: 1, lookback: "CURRENT" },
        joinOperator: "AND",
        enabled: true,
      },
      {
        id: "pi_2",
        left: { source: "HLC3", timeframe: "M15", period: 1, lookback: "CURRENT" },
        operator: "CROSSES_ABOVE",
        right: { source: "OHLC4", timeframe: "MO1", period: 20, lookback: "PREVIOUS" },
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
    filterGroups: [
      { groupId: "grp_1", title: "Base Mandatory Filter", matchMode: "ALL", minPassN: 1, conditionsJson: "[]" },
    ],
  };
}

function validScreenerPayload(userId, db, overrides = {}) {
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
    createdAt: serverTimestampFor(db),
    updatedAt: serverTimestampFor(db),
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

test("Unauthenticated user: cannot read or write sync_state, watchlist, or screeners", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sync_state").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("screeners").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: serverTimestampFor(unauthDb),
    })
  );
});

test("Cross-user isolation: Bob cannot get, list, create, update, or delete Alice's watchlist or screeners", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: timestampFromMillis(db, Date.now() - 5000),
    });
    await db.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").set({
      ...validScreenerPayload(ALICE_UID, db),
      createdAt: timestampFromMillis(db, Date.now() - 5000),
      updatedAt: timestampFromMillis(db, Date.now() - 5000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("RELIANCE_DOT_NS").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("TCS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "TCS.NS",
      createdAt: serverTimestampFor(bobDb),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("screeners").doc("scr_1").delete());
});

test("Owner sync_state: Alice can create and update sync_state while preserving createdAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileRef = aliceDb.collection("users").doc(ALICE_UID).collection("sync_state").doc("profile");

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: serverTimestampFor(aliceDb),
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  const snap = await assertSucceeds(profileRef.get());
  const originalCreatedAt = snap.data().createdAt;

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: originalCreatedAt,
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Tampering with createdAt must fail
  await assertFails(
    profileRef.set({
      userId: ALICE_UID,
      seededFromLocal: true,
      createdAt: timestampFromMillis(aliceDb, 1000),
      updatedAt: serverTimestampFor(aliceDb),
    })
  );
});

test("Owner watchlist: Alice can add, list, and remove pinned symbols with safe doc IDs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const watchlistCol = aliceDb.collection("users").doc(ALICE_UID).collection("watchlist");

  await assertSucceeds(
    watchlistCol.doc("M_AMP_M_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "M&M.NS",
      createdAt: serverTimestampFor(aliceDb),
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  await assertSucceeds(
    watchlistCol.doc("ITCHOTELS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "ITCHOTELS.NS",
      createdAt: serverTimestampFor(aliceDb),
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Partial update preserving immutable createdAt & userId must succeed
  await assertSucceeds(
    watchlistCol.doc("M_AMP_M_DOT_NS").update({
      symbol: "M&M.NS",
      updatedAt: serverTimestampFor(aliceDb),
    })
  );
  await assertSucceeds(
    watchlistCol.doc("ITCHOTELS_DOT_NS").update({
      symbol: "ITCHOTELS.NS",
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Overwriting createdAt on an existing watchlist item must fail
  await assertFails(
    watchlistCol.doc("M_AMP_M_DOT_NS").update({
      symbol: "M&M.NS",
      createdAt: timestampFromMillis(aliceDb, 1000),
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Invalid doc ID characters (raw '.') must be rejected
  await assertFails(
    watchlistCol.doc("RELIANCE.NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      createdAt: serverTimestampFor(aliceDb),
    })
  );

  // Ghost fields must be rejected
  await assertFails(
    watchlistCol.doc("TCS_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "TCS.NS",
      extraAdmin: true,
      createdAt: serverTimestampFor(aliceDb),
    })
  );

  await assertSucceeds(watchlistCol.get());
  await assertSucceeds(watchlistCol.doc("M_AMP_M_DOT_NS").delete());
});

test("Owner screeners: Alice can create, update, list, and delete both built-in and custom screeners", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const screenersCol = aliceDb.collection("users").doc(ALICE_UID).collection("screeners");

  await assertSucceeds(
    screenersCol.doc("builtin_intraday").set(
      validScreenerPayload(ALICE_UID, aliceDb, {
        name: "Intraday",
        isBuiltIn: true,
        screenerTab: "INTRADAY",
      })
    )
  );

  await assertSucceeds(screenersCol.doc("scr_custom_1").set(validScreenerPayload(ALICE_UID, aliceDb)));

  const snap = await assertSucceeds(screenersCol.doc("scr_custom_1").get());
  const originalCreatedAt = snap.data().createdAt;

  // Valid update preserving createdAt
  await assertSucceeds(
    screenersCol.doc("scr_custom_1").set({
      ...validScreenerPayload(ALICE_UID, aliceDb, { name: "Updated Scanner" }),
      createdAt: originalCreatedAt,
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Spoofed userId must fail
  await assertFails(
    screenersCol.doc("scr_spoof").set(validScreenerPayload(BOB_UID, aliceDb))
  );

  // Invalid conditionConfig timeframe must fail
  const badCfg = validConditionConfig();
  badCfg.downFrom52WHighTimeframe = "BAD_TF";
  await assertFails(
    screenersCol.doc("scr_bad_cfg").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badCfg }))
  );

  // Invalid priceVsMaJoin operator must fail
  const badMaJoinCfg = validConditionConfig();
  badMaJoinCfg.priceVsMaJoin = "XOR";
  await assertFails(
    screenersCol.doc("scr_bad_ma_join").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMaJoinCfg }))
  );

  // Invalid overallMatchMode must fail
  const badMatchCfg = validConditionConfig();
  badMatchCfg.overallMatchMode = "XOR";
  await assertFails(
    screenersCol.doc("scr_bad_match_mode").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMatchCfg }))
  );

  // Invalid overallMinMatchCount (< 1) must fail
  const badMinMatchCfg = validConditionConfig();
  badMinMatchCfg.overallMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_min_match").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMinMatchCfg }))
  );

  // Invalid top-level conditionMatchMode must fail
  await assertFails(
    screenersCol.doc("scr_bad_top_match").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionMatchMode: "AT_MOST_N" }))
  );

  // Invalid priceIndicatorsJoin must fail
  const badPiJoinCfg = validConditionConfig();
  badPiJoinCfg.priceIndicatorsJoin = "XOR";
  await assertFails(
    screenersCol.doc("scr_bad_pi_join").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badPiJoinCfg }))
  );

  // Invalid priceIndicatorsMinMatchCount (< 1) must fail
  const badPiMinCfg = validConditionConfig();
  badPiMinCfg.priceIndicatorsMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_pi_min").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badPiMinCfg }))
  );

  // Invalid priceVsMaMatchMode must fail
  const badPmaModeCfg = validConditionConfig();
  badPmaModeCfg.priceVsMaMatchMode = "INVALID";
  await assertFails(
    screenersCol.doc("scr_bad_pma_mode").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badPmaModeCfg }))
  );

  // Invalid maCrossMinMatchCount (< 1) must fail
  const badMacMinCfg = validConditionConfig();
  badMacMinCfg.maCrossMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_mac_min").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMacMinCfg }))
  );

  // Built-in Most Bought and MTF Most Traded screeners with full Match Any N conditionConfig succeed
  await assertSucceeds(
    screenersCol.doc("builtin_most_bought").set(
      validScreenerPayload(ALICE_UID, aliceDb, {
        name: "Most Bought",
        isBuiltIn: true,
        screenerTab: "MOST_BOUGHT",
      })
    )
  );
  await assertSucceeds(
    screenersCol.doc("builtin_mtf_most_traded").set(
      validScreenerPayload(ALICE_UID, aliceDb, {
        name: "MTF Most Traded",
        isBuiltIn: true,
        screenerTab: "MTF_MOST_TRADED",
      })
    )
  );

  // Invalid marketCapMatchMode must fail
  const badMcapModeCfg = validConditionConfig();
  badMcapModeCfg.marketCapMatchMode = "INVALID";
  await assertFails(
    screenersCol.doc("scr_bad_mcap_mode").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMcapModeCfg }))
  );

  // Invalid downFrom52WHighMinMatchCount (> 20) must fail
  const badH52MinCfg = validConditionConfig();
  badH52MinCfg.downFrom52WHighMinMatchCount = 21;
  await assertFails(
    screenersCol.doc("scr_bad_h52_min").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badH52MinCfg }))
  );

  // Invalid upFrom52WLowMinMatchCount (< 1) must fail
  const badL52MinCfg = validConditionConfig();
  badL52MinCfg.upFrom52WLowMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_l52_min").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badL52MinCfg }))
  );

  // Invalid shareholdingQoqMatchMode must fail
  const badShModeCfg = validConditionConfig();
  badShModeCfg.shareholdingQoqMatchMode = "INVALID";
  await assertFails(
    screenersCol.doc("scr_bad_sh_mode").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badShModeCfg }))
  );

  // Invalid marginScoreMinMatchCount (< 1) must fail
  const badMsMinCfg = validConditionConfig();
  badMsMinCfg.marginScoreMinMatchCount = 0;
  await assertFails(
    screenersCol.doc("scr_bad_ms_min").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: badMsMinCfg }))
  );

  // Unexpected ghost field inside conditionConfig must fail
  const ghostCfg = validConditionConfig();
  ghostCfg.unexpectedExtraField = true;
  await assertFails(
    screenersCol.doc("scr_ghost_cfg").set(validScreenerPayload(ALICE_UID, aliceDb, { conditionConfig: ghostCfg }))
  );

  await assertSucceeds(screenersCol.get());
  await assertSucceeds(screenersCol.doc("scr_custom_1").delete());
});

test("Portfolio: owner can create, update, list, and delete; unauthenticated and cross-user access denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("portfolio").get());

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const portfolioCol = aliceDb.collection("users").doc(ALICE_UID).collection("portfolio");

  await assertSucceeds(
    portfolioCol.doc("RELIANCE_DOT_NS").set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      quantity: 10,
      avgBuyPrice: 1280.5,
      addedAtMillis: 1700000000000,
      createdAt: serverTimestampFor(aliceDb),
      updatedAt: serverTimestampFor(aliceDb),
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
      createdAt: serverTimestampFor(aliceDb),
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
      createdAt: serverTimestampFor(aliceDb),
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
      updatedAt: serverTimestampFor(aliceDb),
    })
  );

  // Cross-user Bob cannot read or delete Alice's portfolio
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("portfolio").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("portfolio").doc("RELIANCE_DOT_NS").delete());

  await assertSucceeds(portfolioCol.doc("RELIANCE_DOT_NS").delete());
});

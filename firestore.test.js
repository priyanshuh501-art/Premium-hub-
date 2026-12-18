const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_1";
const ADMIN_EMAIL = "priyanshuh501@gmail.com";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminDb() {
  return testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();
}

function spoofedAdminDb() {
  return testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();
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

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("products").where("status", "==", "Listed").get());
  await assertFails(unauth.collection("store_config").doc("main").get());
  await assertFails(unauth.collection("orders").where("userId", "==", ALICE_UID).get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("cart").get()
  );
});

test("Admin & Products: verified admin creates/updates products; spoofed email & customer cannot", async () => {
  const now = new Date(Date.now() - 2000);
  const prodPayload = {
    ownerId: ADMIN_UID,
    name: "Studio ANC Headphones",
    brand: "AURALIS",
    category: "Audio",
    description: "Hybrid active noise cancelling wireless headphones.",
    price: 4999,
    oldPrice: 7999,
    rating: 4.8,
    reviewCount: 312,
    etaText: "Free delivery by Tomorrow",
    status: "Listed",
    imageKey: "prod_headphones",
    variants: ["Obsidian", "Champagne"],
    createdAt: now,
    updatedAt: now,
  };

  // Spoofed unverified admin rejected
  await assertFails(
    spoofedAdminDb().collection("products").doc("p_1").set({
      ...prodPayload,
      ownerId: "spoof_uid",
    })
  );

  // Regular customer rejected
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    alice.collection("products").doc("p_1").set({
      ...prodPayload,
      ownerId: ALICE_UID,
    })
  );

  // Verified admin succeeds
  const admin = adminDb();
  await assertSucceeds(admin.collection("products").doc("p_1").set(prodPayload));

  // Admin creates Hidden product
  await assertSucceeds(
    admin.collection("products").doc("p_hidden").set({
      ...prodPayload,
      name: "Secret Draft Item",
      status: "Hidden",
    })
  );

  // Customer can list Listed products only; unfiltered list fails
  await assertSucceeds(
    alice.collection("products").where("status", "==", "Listed").get()
  );
  await assertFails(alice.collection("products").get());
  await assertFails(alice.collection("products").doc("p_hidden").get());

  // Admin partial update succeeds; shadow key rejected
  await assertSucceeds(
    admin.collection("products").doc("p_1").update({
      price: 4499,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    admin.collection("products").doc("p_1").update({
      isVerified: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Wishlist & Cart: strict per-user isolation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice
      .collection("users")
      .doc(ALICE_UID)
      .collection("wishlist")
      .doc("p_1")
      .set({ productId: "p_1", createdAt: now })
  );
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("wishlist").get()
  );
  await assertFails(
    bob.collection("users").doc(ALICE_UID).collection("wishlist").get()
  );

  await assertSucceeds(
    alice
      .collection("users")
      .doc(ALICE_UID)
      .collection("cart")
      .doc("p_1_Obsidian")
      .set({
        productId: "p_1",
        productName: "Studio ANC Headphones",
        brand: "AURALIS",
        variant: "Obsidian",
        unitPrice: 4999,
        imageKey: "prod_headphones",
        quantity: 1,
        createdAt: now,
        updatedAt: now,
      })
  );
  await assertSucceeds(
    alice
      .collection("users")
      .doc(ALICE_UID)
      .collection("cart")
      .doc("p_1_Obsidian")
      .update({ quantity: 2, updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bob
      .collection("users")
      .doc(ALICE_UID)
      .collection("cart")
      .doc("p_1_Obsidian")
      .update({ quantity: 5, updatedAt: new Date(Date.now() - 500) })
  );
});

test("Orders & OrderItems: atomic batch create, customer isolation, cancel Pending, admin fulfillment", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const admin = adminDb();
  const now = new Date(Date.now() - 2000);

  const batch = alice.batch();
  const orderRef = alice.collection("orders").doc("ord_1001");
  batch.set(orderRef, {
    userId: ALICE_UID,
    customerName: "Alice Sen",
    phone: "9876543210",
    address: "42 Park Street, Kolkata 700016",
    paymentMethod: "UPI",
    upiRef: "UPI123456",
    couponCode: "PREMIUM10",
    subtotal: 4999,
    discount: 500,
    deliveryFee: 0,
    total: 4499,
    status: "Pending",
    itemCount: 1,
    itemsSummary: "Studio ANC Headphones x1",
    createdAt: now,
    updatedAt: now,
  });
  batch.set(orderRef.collection("items").doc("item_1"), {
    userId: ALICE_UID,
    productId: "p_1",
    productName: "Studio ANC Headphones",
    variant: "Obsidian",
    unitPrice: 4999,
    quantity: 1,
    imageKey: "prod_headphones",
    createdAt: now,
  });
  await assertSucceeds(batch.commit());

  // Customer query aligned vs unfiltered
  await assertSucceeds(
    alice.collection("orders").where("userId", "==", ALICE_UID).get()
  );
  await assertFails(alice.collection("orders").get());

  // PII isolation: Bob cannot get Alice's order
  await assertFails(bob.collection("orders").doc("ord_1001").get());

  // Customer cannot self-approve order to Delivered
  await assertFails(
    alice.collection("orders").doc("ord_1001").update({
      status: "Delivered",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin advances order status to Confirmed -> Delivered
  await assertSucceeds(
    admin.collection("orders").doc("ord_1001").update({
      status: "Delivered",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Terminal state lock: customer cannot cancel after Delivered
  await assertFails(
    alice.collection("orders").doc("ord_1001").update({
      status: "Cancelled",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("StoreConfig: signed-in get allowed, list denied, only admin can write", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const admin = adminDb();
  const now = new Date(Date.now() - 1000);

  const cfg = {
    shopName: "Premium Hub",
    tagline: "Curated Lifestyle & Tech • India",
    tickerText: "Free Express Delivery above Rs.499 | Code: PREMIUM10",
    heroBadge: "VERIFIED PREMIUM STORE",
    heroTitle: "Signature Collection 2026",
    heroDesc: "Curated audio, wearables, and workspace essentials.",
    upiId: "premiumhub@upi",
    couponCode: "PREMIUM10",
    couponDiscountPercent: 10,
    freeDeliveryThreshold: 499,
    deliveryFee: 49,
    updatedAt: now,
  };

  await assertFails(alice.collection("store_config").doc("main").set(cfg));
  await assertSucceeds(admin.collection("store_config").doc("main").set(cfg));
  await assertSucceeds(alice.collection("store_config").doc("main").get());
  await assertFails(alice.collection("store_config").get());
});

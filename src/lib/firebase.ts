import { getApp, getApps, initializeApp } from "firebase/app";
import { getAuth } from "firebase/auth";
import { getFirestore } from "firebase/firestore";
import { getAnalytics, isSupported } from "firebase/analytics";

// Firebase web configuration is public client-side configuration.
// Keep private service-account credentials out of the website bundle.
const firebaseConfig = {
  apiKey: "AIzaSyCSGie-6n8GsDUzaLrHZ95hEVCz1K-gbVU",
  authDomain: "workly-india.firebaseapp.com",
  projectId: "workly-india",
  storageBucket: "workly-india.firebasestorage.app",
  messagingSenderId: "215114168483",
  appId: "1:215114168483:web:be0f7f5f402c1d72dc2716",
  measurementId: "G-Z24GDEX6WM",
};

export const firebaseApp = getApps().length ? getApp() : initializeApp(firebaseConfig);
export const firebaseAuth = getAuth(firebaseApp);
export const firestore = getFirestore(firebaseApp);

// Analytics is not available in every browser or embedded WebView.
export const analyticsReady =
  typeof window === "undefined"
    ? Promise.resolve(null)
    : isSupported()
        .then((supported) => (supported ? getAnalytics(firebaseApp) : null))
        .catch(() => null);

import { initializeApp, type FirebaseApp, type FirebaseOptions } from 'firebase/app';
import {
  browserLocalPersistence,
  connectAuthEmulator,
  indexedDBLocalPersistence,
  initializeAuth,
  type Auth,
} from 'firebase/auth';
import { connectFirestoreEmulator, getFirestore, type Firestore } from 'firebase/firestore';

export interface Firebase {
  app: FirebaseApp;
  auth: Auth;
  db: Firestore;
}

export const USE_EMULATORS = import.meta.env.VITE_FIREBASE_EMULATORS === 'true';

/** The emulators accept any API key; a `demo-` project can never reach a real one. */
const EMULATOR_CONFIG: FirebaseOptions = { apiKey: 'demo-key', projectId: 'demo-shopsync' };

/**
 * Firebase Hosting serves the site's own project config at this reserved address, so the same build works for dev
 * and prod and no config is committed.
 */
async function hostedConfig(): Promise<FirebaseOptions> {
  const response = await fetch('/__/firebase/init.json');
  if (!response.ok) throw new Error(`Firebase config unavailable (${String(response.status)})`);
  return (await response.json()) as FirebaseOptions;
}

let instance: Promise<Firebase> | undefined;

export function firebase(): Promise<Firebase> {
  instance ??= connect().catch((error: unknown) => {
    instance = undefined; // let a retry fetch the config again
    throw error;
  });
  return instance;
}

async function connect(): Promise<Firebase> {
  const app = initializeApp(USE_EMULATORS ? EMULATOR_CONFIG : await hostedConfig());
  // No popup/redirect resolver: sign-in is anonymous, so no auth iframe or third-party script is ever loaded.
  const auth = initializeAuth(app, { persistence: [indexedDBLocalPersistence, browserLocalPersistence] });
  const db = getFirestore(app);
  if (USE_EMULATORS) {
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
  }
  return { app, auth, db };
}

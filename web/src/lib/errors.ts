import { FirebaseError } from 'firebase/app';
import type { MessageKey } from './i18n';

/** The server couldn't be reached in time. Firestore keeps unsent writes queued forever, so this is a timeout. */
export class OfflineError extends Error {
  constructor(cause: unknown) {
    super('The server could not be reached', { cause });
    this.name = 'OfflineError';
  }
}

export const SERVER_TIMEOUT_MILLIS = 20_000;

export function isPermissionDenied(error: unknown): boolean {
  return error instanceof FirebaseError && error.code.endsWith('permission-denied');
}

function isNetworkError(error: unknown): boolean {
  return (
    error instanceof FirebaseError &&
    (error.code === 'unavailable' || error.code === 'auth/network-request-failed')
  );
}

/** Runs [work]; timeouts and network failures become [OfflineError], other errors pass through. */
export async function withServer<T>(
  work: () => Promise<T>,
  timeoutMillis = SERVER_TIMEOUT_MILLIS,
): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => {
      reject(new OfflineError(new Error(`No answer within ${String(timeoutMillis)} ms`)));
    }, timeoutMillis);
  });
  try {
    return await Promise.race([work(), timeout]);
  } catch (error) {
    throw isNetworkError(error) ? new OfflineError(error) : error;
  } finally {
    clearTimeout(timer);
  }
}

/** The message to show for a failed action. */
export function errorMessage(error: unknown): MessageKey {
  return error instanceof OfflineError ? 'error_offline' : 'error_generic';
}

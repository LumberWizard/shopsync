import { FirebaseError } from 'firebase/app';
import { describe, expect, it } from 'vitest';
import { errorMessage, isPermissionDenied, OfflineError, withServer } from '../src/lib/errors';

describe('withServer', () => {
  it('passes results through', async () => {
    await expect(withServer(() => Promise.resolve(42))).resolves.toBe(42);
  });

  it('turns a server that never answers into OfflineError', async () => {
    await expect(withServer(() => new Promise(() => undefined), 10)).rejects.toBeInstanceOf(OfflineError);
  });

  it('turns network failures into OfflineError', async () => {
    const failure = new FirebaseError('unavailable', 'offline');
    await expect(withServer(() => Promise.reject(failure))).rejects.toBeInstanceOf(OfflineError);
  });

  it('passes other failures through', async () => {
    const denied = new FirebaseError('permission-denied', 'no');
    await expect(withServer(() => Promise.reject(denied))).rejects.toBe(denied);
    expect(isPermissionDenied(denied)).toBe(true);
  });
});

describe('errorMessage', () => {
  it('explains offline failures and keeps the rest generic', () => {
    expect(errorMessage(new OfflineError(null))).toBe('error_offline');
    expect(errorMessage(new Error('boom'))).toBe('error_generic');
  });
});

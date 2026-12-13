// The shared Kotlin domain (domain/src/commonMain), compiled to JavaScript. Kotlin objects are singletons behind
// getInstance(); they're resolved once here so the rest of the web app reads like plain TypeScript.
import {
  Collections as KtCollections,
  HouseholdFields as KtHouseholdFields,
  InviteFields as KtInviteFields,
  Invites as KtInvites,
  Limits as KtLimits,
  UserFields as KtUserFields,
} from 'shopsync-domain';

export { nameKey, parseHousehold, parseInvite, parseUser } from 'shopsync-domain';
export type { WebHousehold, WebInvite, WebMember, WebUser } from 'shopsync-domain';

export const Collections = KtCollections.getInstance();
export const UserFields = KtUserFields.getInstance();
export const HouseholdFields = KtHouseholdFields.getInstance();
export const InviteFields = KtInviteFields.getInstance();
export const Limits = KtLimits.getInstance();
export const Invites = KtInvites.getInstance();

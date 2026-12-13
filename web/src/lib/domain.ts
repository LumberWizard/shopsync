// The shared Kotlin domain (domain/src/commonMain), compiled to JavaScript. Kotlin objects are singletons behind
// getInstance(); they're resolved once here so the rest of the web app reads like plain TypeScript.
import {
  Collections as KtCollections,
  HouseholdCollections as KtHouseholdCollections,
  HouseholdFields as KtHouseholdFields,
  InviteFields as KtInviteFields,
  Invites as KtInvites,
  KeyFields as KtKeyFields,
  Limits as KtLimits,
  ListLimits as KtListLimits,
  Sealing as KtSealing,
  UserFields as KtUserFields,
} from 'shopsync-domain';

export { parseHousehold, parseInvite, parseUser, WebLists } from 'shopsync-domain';
export type {
  WebChange,
  WebHousehold,
  WebImportRow,
  WebInvite,
  WebItem,
  WebItemWrite,
  WebLinkKey,
  WebMember,
  WebRow,
  WebStore,
  WebTile,
  WebUser,
} from 'shopsync-domain';

export const Collections = KtCollections.getInstance();
export const UserFields = KtUserFields.getInstance();
export const HouseholdFields = KtHouseholdFields.getInstance();
export const InviteFields = KtInviteFields.getInstance();
export const Limits = KtLimits.getInstance();
export const Invites = KtInvites.getInstance();
export const HouseholdCollections = KtHouseholdCollections.getInstance();
export const ListLimits = KtListLimits.getInstance();
export const KeyFields = KtKeyFields.getInstance();
export const Sealing = KtSealing.getInstance();

export interface AuditLogDto {
  id: number;
  performedAt: string;
  performedBy: number | null;
  actorEmail: string;
  actorRole: string;
  action: string;
  resourceType: string;
  resourceId: number | null;
  clientId: number | null;
  ipAddress: string | null;
  userAgent: string | null;
  description: string | null;
  oldValues: Record<string, unknown> | null;
  newValues: Record<string, unknown> | null;
}

export interface AuditPageDto {
  content: AuditLogDto[];
  page: number;
  size: number;
  totalElements: number;
}

/** Six visual families (docs/audit-log-design.md §7.1) — enough to scan by, few enough to remember. */
export type AuditFamily = 'create' | 'update' | 'delete' | 'transfer' | 'auth' | 'security';

export const FAMILY_ACTIONS: Record<AuditFamily, string[]> = {
  create: ['CLIENT_CREATED', 'ENGAGEMENT_CREATED', 'DOCUMENT_UPLOADED', 'THREAD_CREATED',
           'MESSAGE_POSTED', 'USER_SIGNED_UP', 'USER_CLIENT_LINKED'],
  update: ['CLIENT_UPDATED', 'ENGAGEMENT_UPDATED', 'ENGAGEMENT_STATUS_CHANGED'],
  delete: ['CLIENT_DELETED', 'ENGAGEMENT_DELETED', 'DOCUMENT_DELETED', 'THREAD_DELETED',
           'USER_CLIENT_UNLINKED'],
  transfer: ['DOCUMENT_DOWNLOADED', 'DOCUMENTS_BULK_DOWNLOADED', 'DATA_EXPORTED'],
  auth: ['AUTH_LOGIN', 'AUTH_LOGOUT'],
  security: ['ACCESS_DENIED', 'AUTH_LOGIN_FAILED'],
};

const ACTION_TO_FAMILY: Record<string, AuditFamily> = Object.fromEntries(
  (Object.entries(FAMILY_ACTIONS) as [AuditFamily, string[]][])
    .flatMap(([family, actions]) => actions.map(a => [a, family])),
) as Record<string, AuditFamily>;

export function familyOf(action: string): AuditFamily {
  return ACTION_TO_FAMILY[action] ?? 'update';
}

/** 'DOCUMENT_UPLOADED' → 'Document uploaded' */
export function actionLabel(action: string): string {
  const words = action.toLowerCase().replaceAll('_', ' ');
  return words.charAt(0).toUpperCase() + words.slice(1);
}

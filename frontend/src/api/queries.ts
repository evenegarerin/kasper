import { useCallback } from 'react';
import { useIsMutating, useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { isApiError } from './client';
import { getHookInfo, meApi, notificationsApi, reposApi, tokensApi } from './endpoints';
import type { Id, MailLanguage, NotificationSettings } from './types';

export const queryKeys = {
  me: ['me'] as const,
  tokens: ['tokens'] as const,
  repos: ['repos'] as const,
  repo: (id: Id) => ['repos', String(id)] as const,
  components: (id: Id, branchId: Id) => ['repos', String(id), 'branches', String(branchId), 'components'] as const,
  notificationSettings: ['notification-settings'] as const,
  hook: ['hook'] as const,
};

export function useHookInfo() {
  return useQuery({
    queryKey: queryKeys.hook,
    queryFn: ({ signal }) => getHookInfo(signal),
    staleTime: 15 * 60_000,
    retry: (count, err) => !isApiError(err) && count < 1,
  });
}

export function useMe() {
  return useQuery({ queryKey: queryKeys.me, queryFn: ({ signal }) => meApi.get(signal), retry: false });
}

export function useTokens() {
  return useQuery({ queryKey: queryKeys.tokens, queryFn: ({ signal }) => tokensApi.list(signal) });
}

export function useRepos() {
  return useQuery({ queryKey: queryKeys.repos, queryFn: ({ signal }) => reposApi.list(signal) });
}

export function useRepo(id: Id) {
  return useQuery({ queryKey: queryKeys.repo(id), queryFn: ({ signal }) => reposApi.get(id, signal) });
}

export function useComponents(id: Id, branchId: Id | undefined) {
  return useQuery({
    queryKey: queryKeys.components(id, branchId ?? ''),
    queryFn: ({ signal }) => reposApi.components(id, branchId as Id, signal),
    enabled: branchId !== undefined,
  });
}

export function useNotificationSettings() {
  return useQuery({ queryKey: queryKeys.notificationSettings, queryFn: ({ signal }) => notificationsApi.get(signal) });
}

export function useCreateToken() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (name: string) => tokensApi.create(name),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.tokens }),
  });
}

export function useDeleteToken() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: Id) => tokensApi.remove(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.tokens }),
  });
}

export function useAddEmail() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (email: string) => meApi.addEmail(email),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.me }),
  });
}

export function useRemoveEmail() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (email: string) => meApi.removeEmail(email),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.me }),
  });
}

export function useUpdateMailLanguage() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (mailLanguage: MailLanguage) => meApi.updateMailLanguage(mailLanguage),
    onSuccess: (user) => qc.setQueryData(queryKeys.me, user),
  });
}

export function useDeleteRepo() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: Id) => reposApi.remove(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.repos, exact: true }),
  });
}

export function useDeleteBranch(repoId: Id) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (branchId: Id) => reposApi.removeBranch(repoId, branchId),
    onSuccess: (_data, branchId) => {
      qc.removeQueries({ queryKey: queryKeys.components(repoId, branchId) });
      return Promise.all([
        qc.invalidateQueries({ queryKey: queryKeys.repo(repoId), exact: true }),
        qc.invalidateQueries({ queryKey: queryKeys.repos, exact: true }),
      ]);
    },
  });
}

export type NotificationSettingsEdit = (settings: NotificationSettings) => NotificationSettings;

interface PendingNotificationEdit {
  edit: NotificationSettingsEdit;
}

interface NotificationDrafts {
  confirmed: NotificationSettings | undefined;
  pending: PendingNotificationEdit[];
}

const notificationDrafts = new WeakMap<QueryClient, NotificationDrafts>();

function draftsFor(qc: QueryClient): NotificationDrafts {
  let drafts = notificationDrafts.get(qc);
  if (!drafts) {
    drafts = { confirmed: undefined, pending: [] };
    notificationDrafts.set(qc, drafts);
  }
  return drafts;
}

function applyEdits(confirmed: NotificationSettings, edits: PendingNotificationEdit[]): NotificationSettings {
  return edits.reduce((settings, entry) => entry.edit(settings), confirmed);
}

function settleEdit(qc: QueryClient, entry: PendingNotificationEdit, saved?: NotificationSettings) {
  const drafts = draftsFor(qc);
  drafts.pending = drafts.pending.filter((pending) => pending !== entry);
  if (saved) drafts.confirmed = saved;
  if (drafts.confirmed) qc.setQueryData(queryKeys.notificationSettings, applyEdits(drafts.confirmed, drafts.pending));
}

export function useUpdateNotificationSettings({ onError }: { onError?: (error: unknown) => void } = {}) {
  const qc = useQueryClient();
  const saving = useIsMutating({ mutationKey: queryKeys.notificationSettings }) > 0;
  const mutation = useMutation({
    mutationKey: queryKeys.notificationSettings,
    scope: { id: 'notification-settings' },
    mutationFn: (entry: PendingNotificationEdit) => {
      const drafts = draftsFor(qc);
      const index = drafts.pending.indexOf(entry);
      if (!drafts.confirmed || index < 0) return Promise.reject(new Error('Notification settings change is no longer pending.'));
      return notificationsApi.update(applyEdits(drafts.confirmed, drafts.pending.slice(0, index + 1)));
    },
    onSuccess: (saved, entry) => settleEdit(qc, entry, saved),
    onError: (error, entry) => {
      settleEdit(qc, entry);
      onError?.(error);
    },
  });
  const { mutate } = mutation;

  const change = useCallback(
    (edit: NotificationSettingsEdit) => {
      const current = qc.getQueryData<NotificationSettings>(queryKeys.notificationSettings);
      if (!current) return;
      const drafts = draftsFor(qc);
      if (drafts.pending.length === 0) drafts.confirmed = current;
      const entry: PendingNotificationEdit = { edit };
      drafts.pending.push(entry);
      void qc.cancelQueries({ queryKey: queryKeys.notificationSettings });
      if (drafts.confirmed) qc.setQueryData(queryKeys.notificationSettings, applyEdits(drafts.confirmed, drafts.pending));
      mutate(entry);
    },
    [qc, mutate],
  );

  return { change, saving };
}

export function useExportData() {
  return useMutation({ mutationFn: () => meApi.exportData() });
}

export function useDeleteAccount() {
  return useMutation({ mutationFn: (password: string) => meApi.remove(password) });
}

export function useUnsubscribe() {
  return useMutation({ mutationFn: (token: string) => notificationsApi.unsubscribe(token) });
}

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { isApiError } from './client';
import { getHookInfo, meApi, notificationsApi, reposApi, tokensApi } from './endpoints';
import type { Id, MailLanguage, NotificationSettings } from './types';

export const queryKeys = {
  me: ['me'] as const,
  tokens: ['tokens'] as const,
  repos: ['repos'] as const,
  repo: (id: Id) => ['repos', String(id)] as const,
  technologies: (id: Id, branchId: Id) => ['repos', String(id), 'branches', String(branchId), 'technologies'] as const,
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

export function useTechnologies(id: Id, branchId: Id | undefined) {
  return useQuery({
    queryKey: queryKeys.technologies(id, branchId ?? ''),
    queryFn: ({ signal }) => reposApi.technologies(id, branchId as Id, signal),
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
      qc.removeQueries({ queryKey: queryKeys.technologies(repoId, branchId) });
      return Promise.all([
        qc.invalidateQueries({ queryKey: queryKeys.repo(repoId), exact: true }),
        qc.invalidateQueries({ queryKey: queryKeys.repos, exact: true }),
      ]);
    },
  });
}

export function useUpdateNotificationSettings() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (settings: NotificationSettings) => notificationsApi.update(settings),
    onSuccess: (saved) => qc.setQueryData(queryKeys.notificationSettings, saved),
  });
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

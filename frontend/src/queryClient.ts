import { QueryCache, QueryClient } from '@tanstack/react-query';
import { isApiError } from './api/client';
import { queryKeys } from './api/queries';

export function createQueryClient(overrides: { retry?: boolean } = {}): QueryClient {
  const client: QueryClient = new QueryClient({
    queryCache: new QueryCache({
      onError: (err, query) => {
        if (isApiError(err, 401) && query.queryKey[0] !== queryKeys.me[0]) {
          void client.invalidateQueries({ queryKey: queryKeys.me });
        }
      },
    }),
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        refetchOnWindowFocus: false,
        retry:
          overrides.retry === false
            ? false
            : (count, err) => !(isApiError(err) && err.status < 500) && count < 2,
      },
      mutations: { retry: false },
    },
  });
  return client;
}

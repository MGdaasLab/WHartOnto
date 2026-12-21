import { MutationCache, QueryCache, QueryClient, type DefaultOptions } from '@tanstack/react-query';
import { showErrorToast } from '../components/ui';

type ErrorToastMeta = {
  suppressGlobalErrorToast?: boolean;
};

export const suppressGlobalErrorToastMeta = { suppressGlobalErrorToast: true } satisfies ErrorToastMeta;

function notifyError(error: unknown) {
  showErrorToast(error);
}

function shouldNotifyError(meta: unknown) {
  return !(meta && typeof meta === 'object' && (meta as ErrorToastMeta).suppressGlobalErrorToast);
}

export function createAppQueryClient(defaultOptions?: DefaultOptions) {
  return new QueryClient({
    queryCache: new QueryCache({
      onError: (error, query) => {
        if (shouldNotifyError(query.meta)) {
          notifyError(error);
        }
      }
    }),
    mutationCache: new MutationCache({
      onError: (error, _variables, _context, mutation) => {
        if (shouldNotifyError(mutation.meta)) {
          notifyError(error);
        }
      }
    }),
    defaultOptions
  });
}

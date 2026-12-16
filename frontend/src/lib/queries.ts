import { useQuery } from '@tanstack/react-query';
import { api } from './api';
import type { Exc, Me } from './types';

export const useMe = () => useQuery({ queryKey: ['me'], queryFn: () => api.get<Me>('/api/v1/me'), retry: false });
export const useExceptions = () => useQuery({ queryKey: ['exceptions'], queryFn: () => api.get<Exc[]>('/api/v1/exceptions') });

/** Server business time (IST rules run on it); falls back to the browser clock. */
export function useNow(): number {
  const me = useMe();
  return me.data ? Date.parse(me.data.now) : Date.now();
}

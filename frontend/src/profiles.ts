// Switching the patient being viewed (a mobile number can be a whole family's): the server keeps the selection in
// the session; everything cached for the previous patient is dropped.
import type { QueryClient } from '@tanstack/react-query'
import { api } from './api'

export async function selectProfile(qc: QueryClient, nationalId: string): Promise<void> {
  const me = await api.selectProfile(nationalId)
  qc.removeQueries({ queryKey: ['notice'] })
  qc.removeQueries({ queryKey: ['notifications'] })
  qc.setQueryData(['me'], me)
}

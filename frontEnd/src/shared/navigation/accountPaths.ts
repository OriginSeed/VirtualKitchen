/** Where the Account page and its sections live. */
export const ACCOUNT_PATH = '/kitchen/settings'

export type AccountSectionId = 'profile' | 'credits' | 'diet-health' | 'ai-quality' | 'privacy' | 'help'

export const accountPath = (section: AccountSectionId) => `${ACCOUNT_PATH}#${section}`

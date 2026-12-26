/** Draft keys of the chat on the Create page: its options, and each conversation's unsent message. */
export const CREATE_CHAT_OPTIONS_KEY = 'assistant.create.options'

export const createChatDraftKey = (conversationId = '') => `assistant.create.chat.${conversationId}`

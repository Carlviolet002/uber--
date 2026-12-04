// 聊天全局状态：三端布局壳共用的未读数（30s 轮询 /chat/unread）。
// 平台站内消息（shopStats.unreadCount）与聊天未读分开计数，互不覆盖。
import { defineStore } from 'pinia'
import { chatUnread } from '@/api'
import { resolveChatIdentity, chatParams } from '@/composables/useChatIdentity'

export const useChatStore = defineStore('chat', {
  state: () => ({
    unread: 0,
    role: '',
    peerId: null
  }),
  actions: {
    /** role 由调用方（布局壳按所在端）显式传入 */
    async refreshUnread(role) {
      try {
        const identity = await resolveChatIdentity(role)
        this.role = identity.role
        this.peerId = identity.peerId
        const n = await chatUnread(chatParams(identity))
        this.unread = typeof n === 'number' && n > 0 ? n : 0
      } catch (e) {
        // silent 接口失败（mock 模式 / 服务未起）保持 0，不弹错
        this.unread = 0
      }
    },
    clearUnread() {
      this.unread = 0
    }
  }
})

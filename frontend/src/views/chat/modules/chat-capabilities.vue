<script setup lang="ts">
const webEnabled = defineModel<boolean>('webEnabled', { default: false });
const attachmentIds = defineModel<string[]>('attachmentIds', { default: () => [] });
const emit = defineEmits<{ busy: [value: boolean] }>();
defineProps<{ disabled: boolean }>();
const chatStore = useChatStore();
const attachments = ref<Api.Chat.Attachment[]>([]);
const uploading = ref(false);
const fileInput = ref<HTMLInputElement>();
const capabilities = ref({ enabled: false, maxAttachmentMb: 20, maxAttachments: 5, attachmentHours: 24 });
let loadSequence = 0;

onMounted(async () => {
  const { data, error } = await request<typeof capabilities.value>({ url: 'chat/capabilities' });
  if (!error && data) capabilities.value = data;
});
watch(
  () => chatStore.conversationId,
  async conversationId => {
    loadSequence += 1;
    const sequence = loadSequence;
    attachments.value = [];
    attachmentIds.value = [];
    if (!conversationId) return;
    const { data, error } = await request<Api.Chat.Attachment[]>({
      url: 'chat/attachments',
      params: { conversationId }
    });
    if (sequence !== loadSequence || error) return;
    attachments.value = data || [];
    attachmentIds.value = attachments.value.map(a => a.id);
  },
  { immediate: true }
);

async function upload(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  if (file.size > capabilities.value.maxAttachmentMb * 1024 * 1024) {
    window.$message?.warning(`附件不能超过 ${capabilities.value.maxAttachmentMb} MB`);
    return;
  }
  uploading.value = true;
  emit('busy', true);
  try {
    if (!chatStore.conversationId && !(await chatStore.createNewSession())) return;
    const conversationId = chatStore.conversationId;
    const { data, error } = await request<Api.Chat.Attachment>({
      url: 'chat/attachments',
      method: 'POST',
      data: { file, conversationId, richLayout: true },
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 240000
    });
    if (error || !data) return;
    if (conversationId === chatStore.conversationId) {
      attachments.value.push(data);
      attachmentIds.value = attachments.value.map(a => a.id);
      window.$message?.success('附件已就绪，可在当前会话中连续提问');
    }
  } finally {
    uploading.value = false;
    emit('busy', false);
  }
}
async function remove(id: string) {
  const { error } = await request({ url: `chat/attachments/${id}`, method: 'DELETE' });
  if (error) return;
  attachments.value = attachments.value.filter(a => a.id !== id);
  attachmentIds.value = attachmentIds.value.filter(a => a !== id);
}
</script>

<template>
  <div class="min-w-0 flex flex-col gap-3">
    <div v-if="capabilities.enabled && attachments.length" class="flex flex-wrap gap-2">
      <NTag
        v-for="file in attachments"
        :key="file.id"
        :closable="!disabled && !uploading"
        :title="`${file.fileName} · 当前会话可用，${capabilities.attachmentHours} 小时后过期`"
        size="medium"
        round
        class="max-w-full"
        @close="remove(file.id)"
      >
        <span class="max-w-[220px] inline-flex items-center gap-1.5 align-middle max-sm:max-w-[180px]">
          <icon-material-symbols:description-outline-rounded class="shrink-0 text-16px" />
          <span class="truncate">{{ file.fileName }}</span>
        </span>
      </NTag>
    </div>
    <slot />
    <div class="flex items-center justify-between gap-2">
      <NButton
        v-if="capabilities.enabled"
        size="small"
        round
        :type="webEnabled ? 'primary' : 'default'"
        :secondary="webEnabled"
        :disabled="disabled"
        :aria-pressed="webEnabled"
        class="search-toggle"
        @click="webEnabled = !webEnabled"
      >
        <template #icon>
          <icon-material-symbols:language />
        </template>
        联网搜索
      </NButton>
      <div class="ml-auto flex shrink-0 items-center gap-2">
        <NTooltip v-if="capabilities.enabled" trigger="hover">
          <template #trigger>
            <NButton
              quaternary
              circle
              size="medium"
              :loading="uploading"
              :disabled="disabled || uploading || attachments.length >= capabilities.maxAttachments"
              :aria-label="uploading ? '正在上传附件' : '添加文件或图片'"
              @click="fileInput?.click()"
            >
              <template #icon>
                <icon-material-symbols:attach-file-rounded class="text-22px" />
              </template>
            </NButton>
          </template>
          <div>添加文件或图片，自动识别文字、图表与图片</div>
          <div>
            最多 {{ capabilities.maxAttachments }} 个，每个 {{ capabilities.maxAttachmentMb }} MB，当前会话
            {{ capabilities.attachmentHours }} 小时有效
          </div>
        </NTooltip>
        <slot name="send" />
      </div>
    </div>
    <input
      ref="fileInput"
      type="file"
      class="hidden"
      accept=".pdf,.doc,.docx,.ppt,.pptx,.txt,.md,.csv,.json,.xlsx,.xls,.png,.jpg,.jpeg,.webp,.gif,.bmp,.tiff"
      @change="upload"
    />
  </div>
</template>

<style scoped>
.search-toggle {
  height: 34px;
  padding: 0 13px;
  font-weight: 500;
}
</style>

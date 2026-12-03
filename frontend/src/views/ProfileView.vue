<template>
  <div class="page">
    <el-card shadow="never" header="个人档案">
      <el-form :model="form" label-width="100px" style="max-width: 720px">
        <el-form-item label="头像缩略图">
          <div class="avatar-upload">
            <img v-if="avatarResult" :src="avatarResult.dataUrl" class="avatar-preview" alt="头像缩略图" />
            <el-avatar v-else :size="64">{{ userStore.realName?.slice(0, 1) }}</el-avatar>
            <div class="avatar-meta">
              <el-button size="small" @click="pickFile">选择图片</el-button>
              <div v-if="avatarResult" class="avatar-compare">
                压缩前 {{ formatKB(avatarResult.originalKB) }} → 压缩后 {{ formatKB(avatarResult.compressedKB) }}
              </div>
            </div>
          </div>
          <input ref="fileInput" type="file" accept="image/*" hidden @change="onPicked" />
        </el-form-item>
        <el-form-item label="登录账号">
          <el-input :model-value="userStore.info?.username" disabled />
        </el-form-item>
        <el-form-item label="角色">
          <el-input :model-value="userStore.info?.roleLabel" disabled />
        </el-form-item>
        <el-form-item label="姓名"><el-input v-model="form.realName" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="form.phone" /></el-form-item>
        <el-form-item label="邮箱"><el-input v-model="form.email" /></el-form-item>
        <el-form-item label="学院"><el-input v-model="form.college" /></el-form-item>
        <el-form-item label="专业"><el-input v-model="form.major" /></el-form-item>
        <el-form-item label="年级"><el-input v-model="form.grade" placeholder="如 2024" /></el-form-item>
        <el-form-item label="学历">
          <el-select v-model="form.education" style="width: 100%">
            <el-option label="专科" value="专科" />
            <el-option label="本科" value="本科" />
            <el-option label="硕士" value="硕士" />
          </el-select>
        </el-form-item>
        <el-form-item label="技能标签">
          <el-input v-model="form.skills" placeholder="逗号分隔，如：Java,Spring Boot,MySQL,Redis" />
        </el-form-item>
        <el-form-item label="求职意向">
          <el-input v-model="form.jobIntention" placeholder="如：成都 Java后端开发" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="save">保存档案</el-button>
        </el-form-item>
      </el-form>
      <el-alert
        type="info"
        :closable="false"
        title="完善的档案会直接影响岗位匹配得分（技能、学历、意向、完整度五个维度）"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api'
import { useUserStore } from '@/store/user'
import { compressImage, formatKB, type CompressResult } from '@/utils/compressImage'

const userStore = useUserStore()
const saving = ref(false)
/** 头像压缩结果（缩略图 dataURL + 体积对比） */
const avatarResult = ref<CompressResult | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)

function pickFile() {
  fileInput.value?.click()
}

async function onPicked(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    avatarResult.value = await compressImage(file, 400, 0.7)
  } catch {
    ElMessage.error('图片压缩失败，请更换图片')
  }
  // 重置 input，便于重复选择同一文件
  input.value = ''
}
const form = reactive<Record<string, any>>({
  realName: '', phone: '', email: '', college: '', major: '',
  grade: '', education: '', skills: '', jobIntention: ''
})

onMounted(async () => {
  const info = userStore.info ?? (await userStore.loadProfile())
  if (!info) {
    return
  }
  Object.assign(form, {
    realName: info.realName ?? '',
    phone: info.phone ?? '',
    email: info.email ?? '',
    college: info.college ?? '',
    major: info.major ?? '',
    grade: info.grade ?? '',
    education: info.education ?? '',
    skills: info.skills ?? '',
    jobIntention: info.jobIntention ?? ''
  })
})

async function save() {
  if (!form.realName?.trim()) {
    ElMessage.warning('姓名不能为空')
    return
  }
  if (form.phone && !/^1\d{10}$/.test(String(form.phone).trim())) {
    ElMessage.warning('手机号格式不正确，应为 11 位数字')
    return
  }
  if (form.email && !/^[\w.-]+@[\w.-]+\.\w+$/.test(String(form.email).trim())) {
    ElMessage.warning('邮箱格式不正确')
    return
  }
  saving.value = true
  try {
    await authApi.updateProfile({ ...form })
    await userStore.loadProfile()
    ElMessage.success('档案已更新')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.avatar-upload {
  display: flex;
  align-items: center;
  gap: 16px;
}

.avatar-preview {
  width: 64px;
  height: 64px;
  border-radius: 50%;
  object-fit: cover;
  border: 1px solid #e4e7ed;
}

.avatar-meta {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.avatar-compare {
  font-size: 13px;
  color: #67c23a;
}
</style>

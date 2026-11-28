<template>
  <div class="page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>角色 - 权限矩阵</span>
          <div class="header-actions">
            <el-tag v-if="!isAdmin" type="info" effect="plain">只读</el-tag>
            <template v-else>
              <el-button type="success" plain @click="openCreate">新增角色</el-button>
              <el-button :disabled="!dirty || saving" @click="resetDraft">还原</el-button>
              <el-button type="primary" :loading="saving" :disabled="!dirty" @click="save">
                保存修改
              </el-button>
            </template>
          </div>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="tip"
        title="数据来源：sys_user → sys_user_role → sys_role → sys_role_permission → sys_permission。这里显示的权限码，就是后端 @PreAuthorize 校验用的同一份数据。"
      />

      <el-table :data="permRows" v-loading="loading" stripe border class="matrix">
        <el-table-column prop="code" label="权限码" min-width="190" />
        <el-table-column prop="module" label="模块" width="110" />
        <el-table-column
          v-for="role in roles"
          :key="role.roleCode"
          align="center"
          width="150"
        >
          <template #header>
            <div class="role-head">
              <span>{{ role.roleName }}</span>
              <el-button
                v-if="isAdmin && !isSystemRole(role.roleCode)"
                type="danger"
                link
                size="small"
                :loading="deletingRoleCode === role.roleCode"
                @click="handleDeleteRole(role)"
              >
                删除
              </el-button>
            </div>
          </template>
          <template #default="{ row }">
            <el-checkbox
              :model-value="(draft[role.roleCode] ?? []).includes(row.code)"
              :disabled="!isAdmin || locked(role.roleCode, row.code)"
              @change="(val: boolean) => toggle(role.roleCode, row.code, val)"
            />
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="mine">
      <template #header>
        <span>我的权限（{{ userStore.permCount }} 项）</span>
      </template>
      <el-tag v-for="perm in userStore.permissions || []" :key="perm" class="perm-tag" effect="plain">
        {{ perm }}
      </el-tag>
      <span v-if="!userStore.permCount" class="none">当前账号没有任何权限码</span>
    </el-card>

    <!-- 新增角色弹窗：仅院系管理员可打开 -->
    <el-dialog v-model="dialogVisible" title="新增角色" width="460px">
      <el-form ref="roleFormRef" :model="roleForm" :rules="roleRules" label-width="90px">
        <el-form-item label="角色编码" prop="roleCode">
          <el-input v-model="roleForm.roleCode" placeholder="如 INTERN" maxlength="32" />
        </el-form-item>
        <el-form-item label="角色名称" prop="roleName">
          <el-input v-model="roleForm.roleName" placeholder="如 实习生" maxlength="64" />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="roleForm.description" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { rbacApi } from '@/api'
import { useUserStore } from '@/store/user'
import type { RolePerm } from '@/types/api'

const userStore = useUserStore()
const roles = ref<RolePerm[]>([])
/** 可编辑草稿：roleCode -> 该角色勾选的权限码列表 */
const draft = ref<Record<string, string[]>>({})
const loading = ref(false)
const saving = ref(false)
/** 正在删除的角色编码（按钮 loading，防重复点击） */
const deletingRoleCode = ref('')

/** 系统内置角色，不允许删除 */
const SYSTEM_ROLE_CODES = ['STUDENT', 'COUNSELOR', 'HR', 'COLLEGE_ADMIN']

/** 新增角色弹窗状态 */
const dialogVisible = ref(false)
const creating = ref(false)
const roleFormRef = ref<FormInstance>()
const roleForm = ref({ roleCode: '', roleName: '', description: '' })
const roleRules: FormRules = {
  roleCode: [
    { required: true, message: '请输入角色编码', trigger: 'blur' },
    {
      pattern: /^[A-Z][A-Z0-9_]*$/,
      message: '编码以大写字母开头，只能含大写字母、数字、下划线',
      trigger: 'blur'
    }
  ],
  roleName: [{ required: true, message: '请输入角色名称', trigger: 'blur' }]
}

/** 只有拥有 user:manage 权限（院系管理员）才能编辑，其余角色只读 */
const isAdmin = computed(() => userStore.hasPerm('user:manage'))

/** 把所有角色的权限码取并集，一行一个权限，列对应角色 */
const permRows = computed(() => {
  const set = new Set<string>()
  roles.value.forEach((role) => role.permissions.forEach((perm) => set.add(perm)))
  return Array.from(set)
    .sort((a, b) => a.localeCompare(b))
    .map((code) => ({ code, module: code.split(':')[0] }))
})

/** 草稿与原始矩阵是否存在差异（有差异才允许保存） */
const dirty = computed(() =>
  roles.value.some((role) => !samePerms(draft.value[role.roleCode] ?? [], role.permissions))
)

/** 把后端矩阵拷贝一份到草稿 */
function resetDraft() {
  draft.value = {}
  roles.value.forEach((role) => {
    draft.value[role.roleCode] = [...role.permissions]
  })
}

function samePerms(a: string[], b: string[]): boolean {
  return [...a].sort().join('|') === [...b].sort().join('|')
}

/** 院系管理员必须保留「用户管理」权限，该复选框禁止取消 */
function locked(roleCode: string, code: string): boolean {
  return roleCode === 'COLLEGE_ADMIN' && code === 'user:manage'
}

function toggle(roleCode: string, code: string, checked: boolean) {
  if (locked(roleCode, code)) return
  const list = draft.value[roleCode] ?? []
  draft.value[roleCode] = checked ? [...list, code] : list.filter((item) => item !== code)
}

function isSystemRole(roleCode: string): boolean {
  return SYSTEM_ROLE_CODES.includes(roleCode)
}

/** 删除自定义角色：失败可能是“系统内置 / 仍有用户”，不做乐观删除，成功后用后端矩阵整体覆盖 */
async function handleDeleteRole(role: RolePerm) {
  const dirtyTip = dirty.value ? '删除后将放弃当前未保存的权限修改。' : ''
  try {
    await ElMessageBox.confirm(
      `确认删除角色“${role.roleName}”吗？删除后不可恢复。${dirtyTip}`,
      '删除角色',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  deletingRoleCode.value = role.roleCode
  try {
    const result = await rbacApi.deleteRole(role.roleCode)
    roles.value = result
    resetDraft()
    ElMessage.success('角色已删除')
  } catch {
    // 后端业务提示（系统内置 / 仍有用户 / 不存在）由 HTTP 封装统一弹出，这里不再重复提示
  } finally {
    deletingRoleCode.value = ''
  }
}

function openCreate() {
  roleForm.value = { roleCode: '', roleName: '', description: '' }
  dialogVisible.value = true
}

async function submitCreate() {
  if (!roleFormRef.value) return
  await roleFormRef.value.validate()
  creating.value = true
  try {
    await rbacApi.createRole({
      roleCode: roleForm.value.roleCode,
      roleName: roleForm.value.roleName,
      description: roleForm.value.description || undefined
    })
    ElMessage.success('角色已创建，可在下方矩阵中为其勾选权限')
    dialogVisible.value = false
    await load()
  } finally {
    creating.value = false
  }
}

async function load() {
  loading.value = true
  try {
    roles.value = await rbacApi.matrix()
    resetDraft()
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  try {
    for (const role of roles.value) {
      const next = draft.value[role.roleCode] ?? []
      // 没改的角色跳过，只提交有变更的
      if (samePerms(next, role.permissions)) continue
      await rbacApi.updatePermissions(role.roleCode, next)
    }
    // 保存后重新拉取，保证页面与数据库一致
    await load()
    ElMessage.success('权限已保存')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.tip {
  margin-bottom: 12px;
}

.matrix {
  width: 100%;
}

.role-head {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.none {
  color: #c0c4cc;
}

.mine {
  margin-top: 4px;
}

.perm-tag {
  margin: 0 8px 8px 0;
}
</style>

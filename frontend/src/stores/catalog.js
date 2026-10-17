import { defineStore } from 'pinia'
import { http } from '@/api/http'

/** 科目与知识点字典，进程内缓存 */
export const useCatalogStore = defineStore('catalog', {
  state: () => ({ subjects: [], kps: {} }),
  actions: {
    async loadSubjects() {
      if (!this.subjects.length) this.subjects = await http.get('/catalog/subjects')
      return this.subjects
    },
    async loadKps(subjectId) {
      if (!subjectId) return []
      if (!this.kps[subjectId]) this.kps[subjectId] = await http.get('/catalog/knowledge-points', { subjectId })
      return this.kps[subjectId]
    },
  },
})

/** 把扁平知识点按父子关系排成带缩进的列表，供下拉框使用 */
export function kpOptions(kps) {
  const children = {}
  kps.forEach((k) => (children[k.parentId ?? 0] ||= []).push(k))
  const out = []
  const walk = (pid, depth) => (children[pid] || []).forEach((k) => {
    out.push({ ...k, depth, label: '　'.repeat(depth) + k.name })
    walk(k.id, depth + 1)
  })
  walk(0, 0)
  return out
}

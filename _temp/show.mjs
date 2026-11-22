import fs from 'node:fs'
const p = (f, re, n, b = 0) => {
  const L = fs.readFileSync(f, 'utf8').split(/\r?\n/)
  L.forEach((l, i) => { if (re.test(l)) { console.log('== ' + f + ':' + (i + 1)); console.log(L.slice(Math.max(0, i - b), i + n).join('\n')) } })
}
p('src/views/teacher/ClassesView.vue', /c\.id === selectedId|^\.class-list|^\.clist|button\.on|^\.classes/, 14, 4)
p('src/views/teacher/MessagesView.vue', /c\.id === activeId|button\.on/, 14, 4)
p('src/views/parent/BindingsView.vue', /relation === r|\.on \{|button\.on/, 12, 4)
p('src/views/student/WrongDetailView.vue', /^\.reason/, 14)
p('src/views/AccountView.vue', /open === 'nickname'/, 12, 8)
p('src/views/student/AnalysisView.vue', /const loading|loading\.value/, 2)
p('src/views/student/ScoresView.vue', /<section v-if="data\?\.summary/, 1)
p('src/views/LoginView.vue', /const usesCode|function switchMode|function goView|const submitText/, 8)

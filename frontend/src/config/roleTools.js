/**
 * 各端「功能」页的入口配置。
 *
 * 四端底部/侧栏只保留主干（首页、错题本、班级、试卷、学情…），其余入口收进功能页，
 * 这样导航不会一长串，功能也不会找不到。每一项都指向已存在的路由，不放占位。
 */
export const ROLE_TOOLS = {
  STUDENT: [
    {
      title: '学习',
      items: [
        { icon: 'camera', label: '拍照录题', to: '/student/photo' },
        { icon: 'pencil', label: '练习', to: '/student/practice' },
        { icon: 'calendar', label: '学习方案', to: '/student/plan' },
        { icon: 'print', label: '错题打印', to: '/student/wrong-book/print' },
        { icon: 'score', label: '成绩查询', to: '/student/scores' },
        { icon: 'growth', label: '成长档案', to: '/student/growth' },
      ],
    },
    {
      title: '班级与答疑',
      items: [
        { icon: 'school', label: '我的班级', to: '/student/classes' },
        { icon: 'users', label: '班级社区', to: '/student/community' },
        { icon: 'chat', label: 'AI 答疑', to: '/student/qa' },
        { icon: 'file', label: '我的作业', to: '/student/assignments' },
      ],
    },
    {
      title: '回顾',
      items: [
        { icon: 'chart', label: '学情分析', to: '/student/analysis' },
        { icon: 'notebook', label: '错题回收站', to: '/student/wrong-book/trash' },
        { icon: 'bell', label: '消息通知', to: '/student/notifications' },
      ],
    },
  ],

  TEACHER: [
    {
      title: '教学',
      items: [
        { icon: 'books', label: '题库', to: '/teacher/questions' },
        { icon: 'camera', label: '拍照导入试卷', to: '/teacher/paper-scan' },
        { icon: 'chat', label: '师生沟通', to: '/teacher/messages' },
        { icon: 'bell', label: '消息通知', to: '/teacher/notifications' },
      ],
    },
    {
      title: '账号',
      items: [{ icon: 'user', label: '账号与密码', to: '/teacher/account' }],
    },
  ],

  PARENT: [
    {
      title: '孩子',
      items: [
        { icon: 'users', label: '绑定管理', to: '/parent/bindings' },
        { icon: 'chat', label: '与老师沟通', to: '/parent/messages' },
        { icon: 'bell', label: '通知', to: '/parent/notifications' },
      ],
    },
    {
      title: '账号',
      items: [{ icon: 'user', label: '账号与密码', to: '/parent/account' }],
    },
  ],

  ADMIN: [
    {
      title: '内容与配置',
      items: [
        { icon: 'school', label: '班级与学校', to: '/admin/classes' },
        { icon: 'books', label: '知识点库', to: '/admin/knowledge' },
        { icon: 'chat', label: '内容审核', to: '/admin/content' },
        { icon: 'bell', label: '公告', to: '/admin/announcements' },
      ],
    },
  ],
}

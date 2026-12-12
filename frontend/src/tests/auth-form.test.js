import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import LoginView from '@/views/LoginView.vue'

const mocks = vi.hoisted(() => ({
  route: { query: {} },
  login: vi.fn(),
  loginBySms: vi.fn(),
  sendCode: vi.fn(),
  register: vi.fn(),
  replace: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRoute: () => mocks.route,
  useRouter: () => ({ replace: mocks.replace }),
}))
vi.mock('@/stores/auth', () => ({
  useAuthStore: () => ({
    login: mocks.login,
    loginBySms: mocks.loginBySms,
    sendCode: mocks.sendCode,
    register: mocks.register,
    homePath: '/student',
  }),
}))
vi.mock('@/components/InkField.vue', () => ({ default: { template: '<span />' } }))

const phone = '13800000001'
const code = '123456'
const password = 'Abcd1234'
let wrapper

beforeEach(() => {
  vi.resetAllMocks()
  mocks.route.query = {}
})
afterEach(() => wrapper?.unmount())

function openForm(form) {
  mocks.route.query = form ? { form } : {}
  wrapper = mount(LoginView, { global: { directives: { ink: () => {} } } })
}

async function enterPhone(value = phone) {
  await wrapper.get('input[autocomplete=username]').setValue(value)
}

async function submit() {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

function assertError(message, action) {
  expect(wrapper.get('[role=alert]').text()).toBe(message)
  expect(action).not.toHaveBeenCalled()
  expect(mocks.replace).not.toHaveBeenCalled()
}

describe('登录和注册表单的等价类与边界', () => {
  it.each(['', '1380000000', '138000000011', '23800000001', '1380000000x'])(
    '手机号为（%s）时阻止密码登录', async (value) => {
      openForm()
      await enterPhone(value)
      await wrapper.get('input[autocomplete=current-password]').setValue(password)
      await submit()
      assertError(value ? '请输入正确的手机号' : '请输入手机号或邮箱', mocks.login)
    },
  )

  it('11 位合法手机号与非空密码提交后跳转', async () => {
    openForm()
    await enterPhone()
    await wrapper.get('input[autocomplete=current-password]').setValue(password)
    await submit()
    expect(mocks.login).toHaveBeenCalledWith(phone, password)
    expect(mocks.replace).toHaveBeenCalledWith('/student')
  })

  it('密码登录时空密码被拒绝', async () => {
    openForm()
    await enterPhone()
    await submit()
    assertError('请输入密码', mocks.login)
  })

  it('密码登录失败时留在当前表单并显示错误', async () => {
    openForm()
    mocks.login.mockRejectedValueOnce(new Error('手机号或密码错误'))
    await enterPhone()
    await wrapper.get('input[autocomplete=current-password]').setValue('Wrong1234')
    await submit()
    expect(wrapper.get('[role=alert]').text()).toBe('手机号或密码错误')
    expect(mocks.replace).not.toHaveBeenCalled()
  })

  it.each([['12345', false], [code, true], ['1234567', false], ['12345x', false]])(
    '验证码为 %s 时按六位纯数字规则处理', async (value, valid) => {
      openForm()
      await wrapper.get('button[role=tab]:nth-child(2)').trigger('click')
      await enterPhone()
      await wrapper.get('input[autocomplete=one-time-code]').setValue(value)
      await submit()
      if (valid) {
        expect(mocks.loginBySms).toHaveBeenCalledWith(phone, code)
        expect(mocks.replace).toHaveBeenCalledWith('/student')
      } else {
        assertError('验证码为 6 位数字', mocks.loginBySms)
      }
    },
  )

  it('短信发送和登录使用同一手机号，连续点击只发送一次', async () => {
    openForm()
    await wrapper.get('[role=tab]:nth-child(2)').trigger('click')
    await enterPhone()
    mocks.sendCode.mockResolvedValue({ resendSeconds: 60 })
    const button = wrapper.findAll('button').find(b => b.text() === '获取验证码')
    await Promise.all([button.trigger('click'), button.trigger('click')])
    expect(mocks.sendCode).toHaveBeenCalledTimes(1)
    expect(mocks.sendCode).toHaveBeenCalledWith(phone, 'LOGIN')
  })

  it('邮箱不能提交到短信登录接口', async () => {
    openForm()
    await wrapper.get('[role=tab]:nth-child(2)').trigger('click')
    await enterPhone('abc@example.com')
    await wrapper.get('input[autocomplete=one-time-code]').setValue(code)
    await submit()
    assertError('短信登录请填写手机号，邮箱请使用密码登录', mocks.loginBySms)
  })

  async function fillRegistration(value, confirmation = value) {
    openForm('register')
    await wrapper.get('input[autocomplete=tel]').setValue(phone)
    await wrapper.get('input[autocomplete=one-time-code]').setValue(code)
    await wrapper.get('input[autocomplete=new-password]').setValue(value)
    await wrapper.get('input[placeholder="和上面一致"]').setValue(confirmation)
    await submit()
  }

  it.each([
    [7, false], [8, true], [9, true], [19, true], [20, true], [21, false],
  ])('注册密码为 %i 位时按长度边界处理', async (length, valid) => {
    const value = 'A' + '1'.repeat(length - 1)
    await fillRegistration(value)
    if (valid) {
      expect(mocks.register).toHaveBeenCalledWith(expect.objectContaining({ phone, code, password: value }))
      expect(mocks.replace).toHaveBeenCalledWith('/student')
    } else {
      assertError('密码需 8~20 位且包含字母和数字', mocks.register)
    }
  })

  it.each(['abcdefgh', '12345678'])('注册密码 %s 缺少字母或数字时拒绝', async (value) => {
    await fillRegistration(value)
    assertError('密码需 8~20 位且包含字母和数字', mocks.register)
  })

  it('注册确认密码不一致时拒绝', async () => {
    await fillRegistration(password, 'Abcd1235')
    assertError('两次输入的密码不一致', mocks.register)
  })
})

/**
 * Authentication & User API
 * Handles all user-related API calls
 */

import { apiGet, apiPost } from './client'
import { API } from './endpoints'
import type { Kitchen } from '../types/kitchen'
import type { User } from '../types/User'

export interface KitchenCreateRequest {
  name: string
  ownerId: number
}

export interface AuthResponse {
  token: string
  user: User
}

export interface SignupRequest {
  name: string
  email: string
  password: string
  confirmPassword: string
}

export interface LoginRequest {
  email: string
  password: string
}

export interface ResetPasswordRequest {
  email: string
  /** Handed out by `verifyPasswordResetOtp`: only whoever entered the code may set the password. */
  resetToken: string
  newPassword: string
  confirmNewPassword: string
}

export const KitchenApi = {
  /**
   * Create a new kitchen
   */
  async createKitchen(data: KitchenCreateRequest): Promise<Kitchen> {
    return apiPost<Kitchen>(API.kitchen.list, data)
  },

  /**
   * Get kitchen by owner ID
   */
  async getKitchenByOwnerId(ownerId: number): Promise<Kitchen | Kitchen[]> {
    return apiGet<Kitchen | Kitchen[]>(API.kitchen.byOwnerId(ownerId))
  },
}

/**
 * Full authentication API: email/password, Google OAuth, and OTP-based flows.
 */
export const AuthenticationApi = {
  async signup(data: SignupRequest): Promise<User> {
    return apiPost<User>(API.auth.signup, data)
  },

  async login(data: LoginRequest): Promise<AuthResponse> {
    return apiPost<AuthResponse>(API.auth.login, data)
  },

  async loginWithGoogle(idToken: string): Promise<AuthResponse> {
    return apiPost<AuthResponse>(API.auth.google, { idToken })
  },

  async me(): Promise<User> {
    return apiGet<User>(API.auth.me)
  },

  async sendEmailVerificationOtp(email: string): Promise<void> {
    await apiPost(API.auth.sendEmailOtp, { email })
  },

  /** `password`: the one typed when signing up. It becomes the account's, whoever created the account before. */
  async verifyEmailOtp(email: string, otp: string, password?: string): Promise<AuthResponse> {
    return apiPost<AuthResponse>(API.auth.verifyEmailOtp, { email, otp, password })
  },

  async sendLoginOtp(email: string): Promise<void> {
    await apiPost(API.auth.sendLoginOtp, { email })
  },

  async verifyLoginOtp(email: string, otp: string): Promise<AuthResponse> {
    return apiPost<AuthResponse>(API.auth.verifyLoginOtp, { email, otp })
  },

  async forgotPassword(email: string): Promise<void> {
    await apiPost(API.auth.forgotPassword, { email })
  },

  async verifyPasswordResetOtp(email: string, otp: string): Promise<{ resetToken: string }> {
    return apiPost<{ resetToken: string }>(API.auth.verifyPasswordResetOtp, { email, otp })
  },

  async resetPassword(data: ResetPasswordRequest): Promise<void> {
    await apiPost(API.auth.resetPassword, data)
  },
}


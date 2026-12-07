'use strict';

const { z } = require('zod');

const email = z
  .string({ required_error: 'Email is required.' })
  .trim()
  .toLowerCase()
  .email('Enter a valid email address.')
  .max(254, 'Email is too long.');

const password = z
  .string({ required_error: 'Password is required.' })
  .min(8, 'Password must be at least 8 characters.')
  .max(128, 'Password is too long.')
  .regex(/[A-Za-z]/, 'Password must include a letter.')
  .regex(/[0-9]/, 'Password must include a number.');

const name = z
  .string({ required_error: 'Name is required.' })
  .trim()
  .min(1, 'Name is required.')
  .max(80, 'Name is too long.');

const registerSchema = z
  .object({
    email,
    password,
    name,
    deviceName: z.string().trim().max(120).optional(),
  })
  .strict();

const loginSchema = z
  .object({
    email,
    password: z.string({ required_error: 'Password is required.' }).min(1).max(128),
    deviceName: z.string().trim().max(120).optional(),
  })
  .strict();

const refreshSchema = z.object({ refreshToken: z.string().min(20).max(512) }).strict();

const logoutSchema = z.object({ refreshToken: z.string().min(20).max(512).optional() }).strict();

const googleSchema = z
  .object({
    idToken: z.string({ required_error: 'Google ID token is required.' }).min(100),
    deviceName: z.string().trim().max(120).optional(),
  })
  .strict();

const forgotSchema = z.object({ email }).strict();

const resetSchema = z
  .object({
    email,
    code: z.string().trim().regex(/^\d{6}$/, 'Enter the 6-digit reset code.'),
    newPassword: password,
  })
  .strict();

const changePasswordSchema = z
  .object({
    currentPassword: z.string().min(1).max(128),
    newPassword: password,
  })
  .strict();

const updateProfileSchema = z
  .object({
    name: name.optional(),
    photoUrl: z
      .string()
      .trim()
      .max(2048)
      .refine((value) => value === '' || /^https:\/\//i.test(value), {
        message: 'Photo URL must use HTTPS.',
      })
      .optional(),
  })
  .strict()
  .refine((value) => Object.keys(value).length > 0, { message: 'Nothing to update.' });

const deleteAccountSchema = z
  .object({
    password: z.string().max(128).optional(),
    confirmation: z.literal('DELETE', {
      errorMap: () => ({ message: 'Type DELETE to confirm account deletion.' }),
    }),
  })
  .strict();

const entityTypes = ['PERSONS', 'CREDITS', 'EVENTS', 'PAYMENTS', 'ADJUSTMENTS', 'REMINDERS'];
const entityKeys = ['persons', 'credits', 'events', 'payments', 'adjustments', 'reminders'];

const recordObject = z.record(z.string(), z.unknown());

const syncSchema = z
  .object({
    records: z
      .object(
        Object.fromEntries(
          entityKeys.map((key) => [key, z.array(recordObject).max(2000).optional()])
        )
      )
      .strict()
      .optional(),
    tombstones: z
      .array(
        z
          .object({
            entityType: z.enum(entityKeys),
            entityId: z.string().trim().min(1).max(160),
            deletedAt: z.number().int().positive(),
          })
          .strict()
      )
      .max(10000)
      .optional(),
  })
  .strict();

module.exports = {
  email,
  password,
  name,
  registerSchema,
  loginSchema,
  refreshSchema,
  logoutSchema,
  googleSchema,
  forgotSchema,
  resetSchema,
  changePasswordSchema,
  updateProfileSchema,
  deleteAccountSchema,
  syncSchema,
  entityTypes,
  entityKeys,
};

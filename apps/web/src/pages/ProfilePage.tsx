import { useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocation, useNavigate } from 'react-router-dom';
import { KeyRound, Mail, Save, Shield, ShieldAlert, ShieldCheck, Trash2, Upload, UserCheck, UserRound } from 'lucide-react';
import { api } from '../api/client';
import type { MeResponse, UserSummary } from '../api/types';
import { Button, Card, TextField, showErrorToast, showSuccessToast } from '../components/ui';
import { ProfileTokensTab } from './ProfileTokensTab';
import { evaluatePasswordStrength, PASSWORD_STRENGTH_META, type PasswordStrength } from './profilePasswordStrength';

const ALLOWED_AVATAR_TYPES = new Set(['image/png', 'image/jpeg', 'image/webp']);
const MAX_AVATAR_FILE_SIZE = 1024 * 1024;

const PROFILE_TABS = [
  { key: 'profile', label: '基本资料', icon: UserRound },
  { key: 'tokens', label: '接入令牌', icon: KeyRound }
] as const;

type ProfileTabKey = (typeof PROFILE_TABS)[number]['key'];

const TAB_BY_PATH: Record<string, ProfileTabKey> = {
  '/profile': 'profile',
  '/profile/security': 'profile',
  '/profile/tokens': 'tokens'
};

/**
 * 个人设置中心:基本资料(含改密码) / 接入令牌(PAT, MCP 用)。
 * Tab 路由化,刷新与直链均保持当前 Tab; /profile/security 兼容旧链接。
 */
export function ProfilePage({
  currentUser,
  onProfileUpdated,
  onPasswordChanged
}: {
  currentUser?: UserSummary;
  onProfileUpdated: (user: UserSummary) => void;
  onPasswordChanged: () => void;
}) {
  const location = useLocation();
  const navigate = useNavigate();
  const activeTab: ProfileTabKey = TAB_BY_PATH[location.pathname] ?? 'profile';
  const profile = useQuery({ queryKey: ['profile'], queryFn: api.profile });
  const effectiveUser = profile.data ?? currentUser;
  const initials = (effectiveUser?.displayName || effectiveUser?.username || 'U').slice(0, 2).toUpperCase();

  function switchTab(key: string) {
    navigate(key === 'profile' ? '/profile' : `/profile/${key}`);
  }

  return (
    <section className="admin-studio-page profile-page">
      <div className="admin-hero surface-card profile-hero">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="profile-hero-main">
          <div className="profile-hero-avatar" aria-hidden="true">
            {effectiveUser?.avatarUrl ? (
              <img src={effectiveUser.avatarUrl} alt="" />
            ) : (
              <span>{initials}</span>
            )}
          </div>
          <div className="admin-hero-copy">
            <span className="admin-hero-badge">
              <UserCheck size={12} aria-hidden="true" />
              IDENTITY & SECURITY · 个人设置中心
            </span>
            <h2>{effectiveUser?.displayName || effectiveUser?.username || '个人账号与安全工作台'}</h2>
            <p>当前登录账号 {effectiveUser?.username ?? '—'}，可修改资料与密码，并管理接入令牌。</p>
            <div className="project-hero-meta">
              <span className="project-meta-pill font-mono">@{effectiveUser?.username ?? '—'}</span>
              {effectiveUser?.systemRole && (
                <span className="project-meta-pill is-status">
                  <ShieldCheck size={12} aria-hidden="true" />
                  {effectiveUser.systemRole}
                </span>
              )}
              <span className="project-meta-pill">
                <Mail size={12} aria-hidden="true" />
                {effectiveUser?.email || '未设置通知邮箱'}
              </span>
            </div>
          </div>
        </div>

        <div className="admin-hero-actions">
          <div className="profile-tab-bar" role="tablist" aria-label="个人设置视图">
            {PROFILE_TABS.map(({ key, label, icon: Icon }) => (
              <button
                key={key}
                type="button"
                role="tab"
                aria-selected={activeTab === key}
                className={`profile-tab-btn${activeTab === key ? ' active' : ''}`}
                onClick={() => switchTab(key)}
              >
                <Icon size={14} aria-hidden="true" />
                <span>{label}</span>
              </button>
            ))}
          </div>
        </div>
      </div>

      {activeTab === 'profile' && (
        <ProfileBasicTab
          user={effectiveUser}
          onProfileUpdated={onProfileUpdated}
          onPasswordChanged={onPasswordChanged}
        />
      )}
      {activeTab === 'tokens' && <ProfileTokensTab />}
    </section>
  );
}

function ProfileBasicTab({
  user,
  onProfileUpdated,
  onPasswordChanged
}: {
  user?: UserSummary;
  onProfileUpdated: (user: UserSummary) => void;
  onPasswordChanged: () => void;
}) {
  const queryClient = useQueryClient();
  const [displayName, setDisplayName] = useState(user?.displayName ?? '');
  const [email, setEmail] = useState(user?.email ?? '');
  const [avatarUrl, setAvatarUrl] = useState(user?.avatarUrl ?? '');

  useEffect(() => {
    if (!user) return;
    setDisplayName(user.displayName);
    setEmail(user.email ?? '');
    setAvatarUrl(user.avatarUrl ?? '');
  }, [user?.id, user?.displayName, user?.email, user?.avatarUrl]);

  const isDirty = Boolean(user) && (
    displayName !== (user?.displayName ?? '') ||
    email !== (user?.email ?? '') ||
    avatarUrl !== (user?.avatarUrl ?? '')
  );

  const updateProfile = useMutation({
    mutationFn: api.updateProfile,
    onSuccess: (updatedUser) => {
      queryClient.setQueryData(['profile'], updatedUser);
      queryClient.setQueryData<MeResponse>(['me'], (current) => (current ? { ...current, user: updatedUser } : current));
      onProfileUpdated(updatedUser);
      showSuccessToast('个人资料已更新');
    }
  });

  function submitProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    updateProfile.mutate({
      displayName: displayName.trim(),
      email: email.trim() || undefined,
      avatarUrl: avatarUrl || undefined
    });
  }

  async function handleAvatarChange(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    if (!ALLOWED_AVATAR_TYPES.has(file.type)) {
      showErrorToast('头像仅支持 PNG、JPG 或 WebP');
      return;
    }
    if (file.size > MAX_AVATAR_FILE_SIZE) {
      showErrorToast('头像不能超过 1MB');
      return;
    }
    try {
      setAvatarUrl(await readFileAsDataUrl(file));
    } catch {
      showErrorToast('头像读取失败，请重新选择');
    }
  }

  return (
    <div className="profile-layout">
      <Card className="surface-card profile-panel profile-panel-divided profile-main-panel">
        <div className="profile-panel-head">
          <div className="profile-panel-title">
            <span className="profile-panel-icon" aria-hidden="true"><UserRound size={18} /></span>
            <div>
              <h3>基本资料</h3>
              <p>更新你在系统中的显示信息和头像。</p>
            </div>
          </div>
          {isDirty && <span className="member-dirty-tag">未保存变更</span>}
        </div>
        <form className="stack-form" onSubmit={submitProfile}>
          <div className="avatar-settings">
            <div className="profile-avatar-preview">
              {avatarUrl ? (
                <img src={avatarUrl} alt="当前头像" />
              ) : (
                <span aria-hidden="true">{(displayName || user?.username || 'U').slice(0, 2).toUpperCase()}</span>
              )}
            </div>
            <div className="avatar-settings-actions">
              <strong>头像</strong>
              <small>支持 PNG、JPG、WebP，最大 1MB。</small>
              <div className="avatar-buttons">
                <label className="btn btn-secondary btn-sm avatar-upload-button">
                  <Upload aria-hidden="true" size={14} />
                  上传头像
                  <input
                    aria-label="上传头像"
                    type="file"
                    accept="image/png,image/jpeg,image/webp"
                    onChange={handleAvatarChange}
                  />
                </label>
                {avatarUrl && (
                  <Button type="button" size="sm" variant="ghost" onClick={() => setAvatarUrl('')}>
                    <Trash2 aria-hidden="true" size={14} />
                    清除
                  </Button>
                )}
              </div>
            </div>
          </div>
          <TextField label="用户名" value={user?.username ?? ''} disabled hint="用户名由系统分配，不可修改" />
          <div className="form-row">
            <TextField label="显示名称" value={displayName} onChange={(event) => setDisplayName(event.target.value)} required />
            <TextField label="邮箱" type="email" value={email} onChange={(event) => setEmail(event.target.value)} hint="用于接收通知（可选）" />
          </div>
          <div className="profile-footer">
            <Button type="submit" variant="primary" disabled={updateProfile.isPending}>
              <Save aria-hidden="true" size={14} />
              {updateProfile.isPending ? '保存中...' : '保存资料'}
            </Button>
          </div>
        </form>
      </Card>
      <ProfileSecurityCard onPasswordChanged={onPasswordChanged} />
    </div>
  );
}

function ProfileSecurityCard({ onPasswordChanged }: { onPasswordChanged: () => void }) {
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  const strength: PasswordStrength = evaluatePasswordStrength(newPassword);
  const strengthMeta = strength === 'empty' ? undefined : PASSWORD_STRENGTH_META[strength];
  const confirmMismatch = newPassword.length > 0 && confirmPassword.length > 0 && newPassword !== confirmPassword;

  const changePassword = useMutation({
    mutationFn: api.changePassword,
    onSuccess: () => {
      showSuccessToast('密码已修改，请重新登录');
      onPasswordChanged();
    }
  });

  function submitPassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (newPassword !== confirmPassword) {
      showErrorToast('两次输入的新密码不一致');
      return;
    }
    changePassword.mutate({
      currentPassword,
      newPassword
    });
  }

  return (
    <Card className="profile-panel profile-panel-divided profile-security-card">
      <div className="profile-panel-head">
        <div className="profile-panel-title">
          <span className="profile-panel-icon" aria-hidden="true"><Shield size={18} /></span>
          <div>
            <h3>修改密码</h3>
            <p>定期更换密码有助于保护账号安全。</p>
          </div>
        </div>
      </div>
      <form className="stack-form" onSubmit={submitPassword}>
        <TextField
          label="旧密码"
          hint="用于验证你的身份"
          type="password"
          value={currentPassword}
          onChange={(event) => setCurrentPassword(event.target.value)}
          autoComplete="current-password"
          required
        />
        <div className="password-field">
          <TextField
            label="新密码"
            hint="至少 8 位，建议包含大小写字母、数字和符号"
            type="password"
            value={newPassword}
            onChange={(event) => setNewPassword(event.target.value)}
            autoComplete="new-password"
            required
          />
          {strengthMeta && (
            <div className="password-strength" data-tone={strengthMeta.tone}>
              <div className="password-strength-track" aria-hidden="true">
                <span className={strengthMeta.segments >= 1 ? 'on' : ''} />
                <span className={strengthMeta.segments >= 2 ? 'on' : ''} />
                <span className={strengthMeta.segments >= 3 ? 'on' : ''} />
              </div>
              <span className="password-strength-label">密码强度：{strengthMeta.label}</span>
            </div>
          )}
        </div>
        <div className={confirmMismatch ? 'field-error' : undefined}>
          <TextField
            label="确认新密码"
            hint="再次输入新密码"
            type="password"
            value={confirmPassword}
            onChange={(event) => setConfirmPassword(event.target.value)}
            autoComplete="new-password"
            required
          />
          {confirmMismatch && <small className="field-error-text">两次输入的密码不一致</small>}
        </div>
        <p className="profile-note">
          <ShieldAlert aria-hidden="true" size={14} />
          修改成功后你将退出登录，需要使用新密码重新登录。
        </p>
        <div className="profile-footer">
          <Button type="submit" variant="primary" disabled={changePassword.isPending}>
            {changePassword.isPending ? '修改中...' : '修改密码'}
          </Button>
        </div>
      </form>
    </Card>
  );
}

function readFileAsDataUrl(file: File) {
  return new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.addEventListener('load', () => {
      if (typeof reader.result === 'string') {
        resolve(reader.result);
      } else {
        reject(new Error('Avatar file result is not a data URL'));
      }
    });
    reader.addEventListener('error', () => reject(reader.error ?? new Error('Avatar file read failed')));
    reader.readAsDataURL(file);
  });
}
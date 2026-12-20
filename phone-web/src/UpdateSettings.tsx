import type { Metadata, PhoneClient, Value } from './api';
import { fileSize, Group, ResourceImage, Row, SettingStatus } from './widgets';

const installMessages: Record<string, string> = {
  preparing: '正在打开电视安装器',
  prepared: '正在打开电视安装器',
  file_dispatched: '请在电视上确认安装',
  committing: '正在打开电视安装器',
  submitted: '正在打开电视安装器',
  confirmation: '请在电视上确认安装',
  confirming: '请在电视上确认安装',
  awaiting_version: '正在核对电视版本',
  success: '更新已安装',
  failed: '安装失败',
  cancelled: '安装已取消',
  interrupted: '安装已中断，请核对实际版本',
  unknown: '安装结果待确认',
};
const activeInstalls = new Set(['preparing', 'prepared', 'file_dispatched', 'committing', 'submitted', 'confirmation', 'confirming', 'awaiting_version']);
const checkable = new Set(['file_dispatched', 'submitted', 'awaiting_version', 'interrupted', 'unknown']);
const channels: Record<string, string> = {stable:'正式版', test:'测试版', independent:'测试版', experimental:'实验版'};

function ReleaseVersion({version, channel}: {version: string; channel?: string}) {
  const label = channel && channels[channel];
  return <span className="update-release-version">{version}{label && <span className="update-channel" data-channel={channel}>{label}</span>}</span>;
}

export function UpdateSettings({client, device, busy, action, install}: {
  client: PhoneClient; device?: Metadata['device']; busy: boolean;
  action: (field: string, value?: Value) => void; install: (sha: string) => void;
}) {
  const update = client.frame?.domains.update || {};
  const available = update.updateAvailable as {version: string; channel?: string; bytes: number; sha256: string; features: string[]; fixes: string[]} | undefined;
  const checking = !!update.updateChecking, downloading = !!update.updateDownloading, verifying = !!update.updateVerifying;
  const state = String(update.updateInstallState || '');
  const connected = client.status === 'connected';
  const installing = !!update.updateInstallBusy || activeInstalls.has(state);
  const transferring = downloading || verifying;
  const total = Number(update.updateTotal) || available?.bytes || 1;
  const received = verifying ? total : Number(update.updateReceived) || 0;
  const displayProgress = transferring || !!update.updateDownloadError;
  const transferMessage = verifying ? '正在校验安装包' : downloading ?
    (update.updateSwitching ? '正在切换下载线路' : '正在下载更新') : String(update.updateDownloadError || '');
  const mainStatus = !connected && state ? '电视正在重新连接。连接后可核对实际版本。' :
    checking ? '正在检查更新' : installing ? installMessages[state] || '正在打开电视安装器' :
    !displayProgress ? String(state === 'success' ? installMessages.success : update.updateCheckError || update.updateUnavailable || update.updateInstallError ||
      installMessages[state] || (!available && update.updateChecked ? '已是最新可用版本' : '')) : '';
  return <>
    <div className="version-mark">
      <ResourceImage className="assistant-launcher-icon" src={client.resource('assets/quiettv-assistant-launcher.png')} alt=""/>
      <strong>Quiet TV</strong>{device && <ReleaseVersion version={device.version} channel={device.channel}/>}
    </div>
    {mainStatus && <p className="sheet-intro update-notice" role="status">{checking&&connected?<SettingStatus tone="progress" label={mainStatus}/>:mainStatus}</p>}
    {available && <Group title="可用更新">
      <Row title="版本" value={<ReleaseVersion version={available.version} channel={available.channel}/>}/>
      <Row title="安装包" value={fileSize(available.bytes)}/>
      {(['features', 'fixes'] as const).flatMap(key => (available[key] || []).map((text, index) =>
        <Row key={`${key}${index}`} title={text}/>))}
    </Group>}
    {displayProgress && <div className="update-transfer">
      <p className="section-note" role="status">{transferring?<SettingStatus tone="progress" label={transferMessage}/>:transferMessage}</p>
      <progress className="update-progress" aria-label="下载进度" max={total} value={received}/>
      <p className="section-note">{fileSize(received)} / {fileSize(total)}</p>
    </div>}
    {client.status === 'ended' ? <a className="secondary-button" href="?tab=help&tool=update">重新连接并核对版本</a> : <>
      {!transferring && !installing && <button className="primary-button" disabled={busy || checking || !connected}
        onClick={() => action('check')}>{checking ? '正在检查…' : '检查更新'}</button>}
      {checking && <button className="secondary-button" disabled={busy || !connected} onClick={() => action('cancelCheck')}>取消检查</button>}
      {available && !checking && !transferring && !installing && !update.updateReady &&
        <button className="secondary-button" disabled={busy || !connected}
          onClick={() => action('download', available.sha256)}>{update.updateDownloadError ? '重新下载' : '下载安装包'}</button>}
      {downloading && !verifying && <button className="secondary-button" disabled={busy || !connected} onClick={() => action('cancelDownload')}>取消下载</button>}
      {available && !!update.updateReady && !checking && !transferring && !installing && <>
        {connected && !!update.updateInstallPermissionRequired && <p className="section-note">请在电视上允许 Quiet TV 安装更新。</p>}
        <button className="secondary-button" disabled={busy || !connected} onClick={() => install(available.sha256)}>在电视安装更新</button>
      </>}
      {!transferring && checkable.has(state) && <button className="secondary-button" disabled={busy || !connected}
        onClick={() => action('reconcile')}>核对电视版本</button>}
    </>}
  </>;
}

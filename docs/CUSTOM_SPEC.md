# Echo Muse カスタム環境・実装仕様書

このドキュメントは、Amazon Echo Show 5（第2世代）上で動作する `echo-muse` フォーク版の環境構成、カスタム機能仕様、ビルド・USBデバッグ（ADB）導入手順をまとめたものです。別の LLM や開発者が作業を引き継ぐ際の基準書として使用してください。

---

## 1. リポジトリ・運用ルール

- **ローカル作業フォルダ**: `G:\Tools\echo-muse\echo-muse`
- **リモート構成**:
  - `origin`: `https://github.com/NEKO1942/echo-muse`（フォーク先）
  - `upstream`: `https://github.com/nuitsjp/echo-muse.git`（本家）
- **運用ルール**:
  - 変更は必ずこのフォークリポジトリ上で行い、**コミット履歴を必ず残す**こと。
  - トークン・認証情報（Spotify の `refresh_token` 等）は絶対にリポジトリにコミットしないこと。

---

## 2. 環境・デバイス構成

### 2.1 Echo Show 5（第2世代）
- **モデル / コードネーム**: `C76N8S` / `cronos`
- **ADB シリアル**: `G091MK0614840ETW`
- **OS**: LineageOS 18.1（`lineage-18.1-20261101-UNOFFICIAL-cronos`）
- **画面解像度**: `960 × 480`（横向き固定。`MainActivity.kt` の `place()` / `label()` は `960×480` 基準の座標系）
- **設定済み項目**:
  - Wi-Fi Country Code: `JP`（`ro.boot.wificountrycode=JP`）
  - 物理ミュートボタン: `gpio-privacy-button.kl`（`key 116 WAKEUP`）
  - USB デバッグ有効、Muse アプリと BLE ペアリング済み
- **純正ファームウェアのバックアップ保管先**: `C:\echo-unlock\backup\`（`mmcblk0.img`, `mmcblk0boot0.img`, `mmcblk0boot1.img`）

### 2.2 開発用 Windows PC（`DESKTOP-3L3HQQ6`）
- **JDK 17**: `C:\Program Files\Java\jdk-17`
  - **重要**: PATH 上の既定 `java` は OpenJDK 25 のため、Gradle 実行時は必ず `JAVA_HOME` を JDK 17 に切り替えること。
- **Android SDK**: `C:\android-sdk`（`platforms;android-35`, `build-tools;35.0.0`）
  - `local.properties`（gitignore 済み）に `sdk.dir=C:/android-sdk` を記載。
- **ADB**: `C:\echo-unlock\platform-tools\adb.exe`
- **Python**: Python 3.11.9

### 2.3 推論サーバー Ubuntu（`neko`）
- **ハードウェア / OS**: Intel N100（4コア / AVX2）、8 GB RAM（7.5 GiB + Swap 4.0 GiB）、Ubuntu 24.04.5 LTS
- **ネットワーク**:
  - LAN IP: `192.168.1.5`
  - Tailscale IP: `100.72.205.21`
- **SSH**: Windows から `ssh NEKO`（`C:\Users\syout\.ssh\id_ed25519` による公開鍵認証設定済み）
- **Irodori-TTS サーバー**:
  - バイナリ: `~/irodori-tts/irodori-0.1.0-linux-x86_64/irodori-server`
  - 参照音声（30秒）: `~/irodori-tts/seia_ref_30s.wav`
  - systemd ユーザーサービス: `~/.config/systemd/user/irodori-tts.service`
  - 待ち受け: `0.0.0.0:18889`（Echo Show 5 からは LAN 経由で `http://192.168.1.5:18889/v1/audio/speech` にアクセス）
- **ローカル音声コマンド＋Wake-on-LAN サーバー**:
  - 配置: `~/echo-muse-voice-cmd/`（Python venv `.venv`、`vosk`、モデル `vosk-model-small-ja-0.22`）
  - 本体: `~/echo-muse-voice-cmd/voice_cmd_server.py`
  - systemd ユーザーサービス: `~/.config/systemd/user/echo-muse-voice-cmd.service`（linger 有効のため再起動後も自動起動）
  - 待ち受け: `0.0.0.0:18891`

---

## 3. ビルド・テスト・USB デバッグ導入手順

PowerShell（Windows）で以下を実行します。

### 3.1 ユニットテスト＆デバッグ APK ビルド
```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Set-Location 'G:\Tools\echo-muse\echo-muse'

.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```
出力 APK: `G:\Tools\echo-muse\echo-muse\app\build\outputs\apk\debug\app-debug.apk`

### 3.2 USB デバッグ（ADB）でのインストール＆起動
```powershell
$adb = 'C:\echo-unlock\platform-tools\adb.exe'

# 接続確認（G091MK0614840ETW が device であること）
& $adb devices

# 上書きインストール＋実行時権限を自動付与
& $adb install -r -g 'G:\Tools\echo-muse\echo-muse\app\build\outputs\apk\debug\app-debug.apk'

# アプリ再起動
& $adb shell am force-stop jp.nuits.echomuse
& $adb shell am start -n jp.nuits.echomuse/.ui.MainActivity
```

### 3.3 よく使うデバッグコマンド
```powershell
$adb = 'C:\echo-unlock\platform-tools\adb.exe'

# クラッシュ・TTS・Spotify 関連ログ確認
& $adb logcat -d -s AndroidRuntime:E IrodoriTtsPlayer:V SpotifyNowPlaying:W MediaPlayer:E

# アプリ専用ディレクトリの確認（デバッグビルドなので run-as が使える）
& $adb shell run-as jp.nuits.echomuse ls -la files

# 画面スクリーンショット取得
& $adb exec-out screencap -p > C:\Users\syout\AppData\Local\Temp\echo_screen.png
```

---

## 4. カスタム実装仕様

本家 `9ec27fd`（SDK v0.5.0）をベースに、以下の5機能を追加しています。

### 4.1 ローカル TTS 音声合成（Irodori-TTS on `neko`）
- **目的**: Echo Muse の返答音声を Muse 標準音声から `neko` 上の Irodori-TTS（百合園セイア声）に差し替える。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/audio/Sbv2TtsPlayer.kt`（本体・`SilentVoicePcmSink`・`Sbv2SentenceBuffer`）
  - `app/src/test/java/jp/nuits/echomuse/audio/Sbv2SentenceBufferTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/service/CallCoordinator.kt`
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseService.kt`
  - `app/src/main/AndroidManifest.xml`（LAN 内 HTTP 通信のため `android:usesCleartextTraffic="true"` を追加）
- **動作仕様**:
  - Muse 側の音声出力は `SilentVoicePcmSink` で無音化。
  - ストリーミングで届く `TranscriptDelta` / `TranscriptDone` を `Sbv2SentenceBuffer` で文単位に分割し、`POST http://192.168.1.5:18889/v1/audio/speech` へ送信（認証トークンおよび話者 ID は `Sbv2TtsPlayer.kt` 内に定義。話者 `seia` ID: `de863f21-0f74-460b-bbf5-7aeddc113a84`）。
  - `Sbv2SentenceBuffer` は句点・感嘆符・疑問符・改行で文を送るほか、14文字以上の節では「、」「，」`,` の位置で先に音声合成へ送る。短い節は細切れにせず次の区切りまで保持する。
  - 音声合成と再生は別々のワーカーで動く。合成ワーカーは次の文を先行して生成し、再生待ちキュー（最大2件）へ渡す。再生ワーカーは順番に再生し、同じ形式の連続した音声では `AudioTrack` を再利用して文間の空白を減らす。
  - **重要（ストリーミング WAV 対応）**: `parseWavHeader()` が WAV ヘッダーを読み取った時点で再生ワーカーへ渡し、16ビット PCM をフレーム単位に揃えて再生する。`irodori-server` のストリーミング WAV（`data` サイズ `0xFFFFFFFF`）は入力の終端まで読み取る。ダウンロードが終わると、再生終了を待たずに次の文の合成を始める。
  - 未送信のテキスト、合成待ち・合成中、再生待ち・再生中、残響のいずれでも `isBusy()` は true を維持する。割り込み・手動終了時は両方のキューを破棄し、HTTP 通信と音声再生を停止する。Muse 側で通話が終了した際に残った未送信テキストは再生待ちに追加する。
  - `isBusy()` を `shouldMuteCallMicForSound` に接続し、再生中のマイク回り込み（エコー）と無音タイムアウトを防止。
  - `CallReplyMonitor` により、Muse の思考中、返答テキストの受信途中（未完了の文を含む）、TTS のキュー待ち・音声合成・再生・残響中は無音タイマーを停止。TTS 再生中は `SPEAKING`、思考・合成中は `THINKING` と表示し、返答終了後に `LISTENING` へ戻して無音時間を最初から計測する。Muse 側が終了した場合（`remote_stop`・`remote_end`）やビデオ通信が切れた場合（`media_lost`）は、SDK の終了処理によるフラッシュから Seia の音声を保護し、再生待ちの音声を待ってから通話を閉じる。手動の終了（`user_hangup`・`back_button`）では待たずに停止する。`remote_stop` または `remote_end` の後に残りの Seia 音声を再生し終えた場合は、同じチャットで次の音声通話を自動的に開き、チャイムなしで聞き取りを再開する（返答待ちは通常15秒、質問後は30秒）。手動終了・発話のない継続ターン・全体の通話時間上限で終了し、自動継続は最大10回。通話終了理由は `Call ended:` としてログに記録する。
- **`neko` 側の運用確認コマンド**:
  ```bash
  ssh NEKO "systemctl --user status irodori-tts.service --no-pager"
  ```
  - 推論設定: `backend: cpu`, `decoder: fast`（24 kHz）, `model_id: pdd-2-step`（`steps: 2`）, `threads: 4`（ウォーム時 約 1.0〜1.5 秒）。
  - 再起動後もログインなしで自動起動させる場合は、`neko` で一度だけ `sudo loginctl enable-linger neko` を実行すること。

### 4.2 カスタム 2D ドット絵アバター（百合園セイア）
- **目的**: Muse サーバー同期アバターの代わりに、同梱した百合園セイアの 2D ドット絵アニメーションを表示する。
- **関連ファイル**:
  - `app/src/main/assets/avatar/`:
    - `still.png`（静止画）
    - `idle.mp4`（待機・聞き取り中: 3.0秒、呼吸＋まばたき）
    - `speaking.mp4`（発話中: 1.2秒、口パク＋まばたき）
    - `working.mp4`（思考中: 1.5秒、考え中表情＋右上の金色 `...`）
    - `waking.mp4`（接続・起動中: 1.4秒、閉眼→半開き→開眼）
    - `idle_read.mp4`（待機バリエーション・読書: 3.6秒、本を読みながら金色のきらめき）
    - `idle_sleepy.mp4`（待機バリエーション・うとうと: 4.0秒、眠そうな半目＋ゆっくりした頷き＋右上の `z` / `Z`）
    - `idle_bird.mp4`（待機バリエーション・小鳥: 3.2秒、肩にシマエナガ＋金色の `♪`）
    - `idle_look_around.mp4`（昼の差し込み・見回し: 3.6秒、中央→左→右→中央へ視線を移す）
    - `idle_sip_tea.mp4`（昼の差し込み・お茶: 3.8秒、ティーカップを持ち上げて一口飲み、少し下ろして目を閉じ微笑む＋湯気。従来の `idle_tea.mp4` を置き換え）
    - `idle_tilt_head.mp4`（昼の差し込み・首かしげ: 2.8秒、約7度首を傾けてこちらを見て、まばたきして戻る）
    - `idle_yawn.mp4`（深夜の差し込み・あくび: 3.6秒、片手を口元に添えて小さくあくびをし、目を細める）
    - `music_listen.mp4`（Spotify 再生中の待機: 3.6秒ループ、目を閉じて微笑み、リズムに合わせて揺れ、金色／淡い `♪` `♫`）
    - `sleeping.mp4`（夜間モード／深夜の睡眠: 4.0秒ループ、完全に目を閉じたまま穏やかに呼吸し、薄い `z` / `Z`）
  - `app/src/main/java/jp/nuits/echomuse/ui/LocalAvatarAssets.kt`
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`
  - `app/src/main/java/jp/nuits/echomuse/ui/IdleMotionRotator.kt`（待機モーション自動ローテーションの状態管理）
- **動画仕様（Echo Show 5 ハードウェアデコーダ互換）**:
  - 解像度: `384 × 384`、背景色: 純白 `#FFFFFF`（白背景の円形カードに継ぎ目なく溶け込む）
  - コーデック: H.264 Constrained Baseline / Level 3.0 / `yuv420p` / `30 fps` / `-movflags +faststart` / 無音（`-an`）
- **動作仕様**:
  - `LocalAvatarAssets.load(context)` が `assets/avatar/*` を `filesDir/custom_avatar_v1` に展開（ファイル未存在またはサイズ変更時のみ上書きコピー）。
  - `MainActivity.kt` の待機画面（エラーなし時）および音声通話画面（`!videoCallEnabled` 時）でローカルアバターを優先表示。
  - 通話フェーズに応じて動画を自動切り替え（`CONNECTING`/`WAKING_VM`→`waking`、`THINKING`→`working`、`SPEAKING`→`speaking`、`LISTENING`/`IDLE`→`idle`）。
- **待機モーションの自動ローテーション**:
  - 通常の待機画面でアイドル表示中（写真／動画スライドショー中・Muse 休止中画面・エラー表示中を除く）に、`IdleMotionRotator` が待機モーションを自動で切り替える。
  - 通常の待機画面では、`StandbyMotionContext`（夜間モード、Spotify 再生中、時刻）に応じて次の優先順でモーションを決める。
    1. 夜間モード（`dimScrimView` 有効）: `sleeping.mp4` に固定。昼の差し込みは出さない。
    2. Spotify 再生中（`isPlaying == true`、夜間モードはオフ）: `music_listen.mp4` に固定。
    3. 深夜（23:00〜05:59、夜間モードはオフ、Spotify は停止中）: `idle_sleepy.mp4` と `sleeping.mp4` を約14〜18秒ずつ交互に再生し、ときどき `idle_yawn.mp4` を1ループ（約3.6秒）挟む。昼用の `idle_look_around` / `idle_sip_tea` / `idle_tilt_head` / `idle_read` / `idle_bird` は出さない。
    4. 昼（06:00〜22:59、夜間モードはオフ、Spotify は停止中）: 基本の `idle.mp4` を約12〜16秒再生したあと、差し込みを1つ挟んで `idle.mp4` に戻る。差し込みは `idle_look_around`（約3.6秒または7.2秒）、`idle_sip_tea`（約3.8秒または7.6秒）、`idle_tilt_head`（約2.8秒または5.6秒）、`idle_read`（約10〜12秒）、`idle_bird`（約10〜12秒）。同じ差し込みが連続して選ばれることはない。昼の待機では `idle_yawn` / `sleeping` / `music_listen` は出さない。
  - 夜間モードの切り替え、Spotify の再生／一時停止、時計の毎秒更新（23:00 と 06:00 の境界）でモードを再判定する。実効モードが変わったときは、準備済みの次クリップへ Surface を差し替える既存の切り替え（`swapClipSeamlessly`）で即座に切り替え、ローテーションを新しいモードの開始クリップからやり直す。
  - 通話開始などで待機画面を離れたとき、スライドショーや休止中画面に入ったとき、`onPause()` / `onDestroy()` ではローテーションのタイマーを停止し、必要なフェーズの動画（`waking` / `working` / `speaking` など）を即座に再生する。待機画面に戻ると、その時点の状態に応じた開始クリップから再開する。
  - 通話中の `LISTENING` / `IDLE` では従来どおり基本の `idle.mp4` を表示する（ローテーションは待機画面のみ）。
  - 切り替え時のちらつき防止: 次の動画を先に `prepareAsync()` で準備し、準備完了後に現在の `MediaPlayer` を外して同じ `TextureView` の Surface へ新しいプレーヤーを接続する（`MainActivity.swapClipSeamlessly`）。切り替えは logcat の `EchoMuseIdleMotion` タグに出力される。
  - 単体テスト: `app/src/test/java/jp/nuits/echomuse/ui/IdleMotionRotatorTest.kt`
- **アバター差し替え方法**: `app/src/main/assets/avatar/` の同梱ファイルを同仕様で置き換えて再ビルド＆インストールするだけで反映される（サイズが変われば自動で再展開される）。

### 4.3 Spotify 再生中表示＆リモート操作
- **目的**: Windows やスマホなど別端末で再生中の Spotify の曲名・アーティスト・ジャケット画像・再生時間・進捗バーを待機画面に表示し、Echo Show 5 から一時停止／再生・スキップ・頭出し操作を行う。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/service/SpotifyNowPlayingClient.kt`
  - `app/src/test/java/jp/nuits/echomuse/service/SpotifyNowPlayingParserTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseUiState.kt`（`spotifyNowPlaying` 追加）
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseService.kt`（クライアント起動／停止と `EchoMuseRuntime` 操作口）
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`（待機画面カード UI）
- **Spotify Developer App 設定**:
  - Client ID: `de9d8cc57d08490a90b45332070e24f7`
  - Redirect URI: `http://127.0.0.1:8888/callback`
  - 必要スコープ: `user-read-currently-playing user-read-playback-state user-modify-playback-state`
  - リモート操作（一時停止・再開・スキップ）には Spotify Premium が必要。
- **認可ファイル配置仕様（Git 管理外）**:
  - アプリ専用領域 `files/spotify_config.json` に以下の形式で配置する:
    ```json
    {"client_id": "de9d8cc57d08490a90b45332070e24f7", "refresh_token": "<PKCEで取得したリフレッシュトークン>"}
    ```
  - ADB での配置例（Windows PowerShell）:
    ```powershell
    Get-Content -LiteralPath 'C:\path\to\spotify_config.json' -Raw |
      & 'C:\echo-unlock\platform-tools\adb.exe' shell run-as jp.nuits.echomuse sh -c 'cat > files/spotify_config.json'
    ```
  - クライアントは `spotify_config.json` の更新日時・サイズ変化を検知して自動再読込するため、配置後にアプリ再ビルドは不要。
- **ポーリング・操作仕様**:
  - 取得先: `GET https://api.spotify.com/v1/me/player/currently-playing`
  - 再生中 3 秒間隔（未再生・一時停止・一時エラー時は 5 秒間隔、通話中は停止）。`204`（セッションなし）で非表示、`401` でアクセストークン再取得、`429` は `Retry-After` を尊重。
  - 操作 API: `PUT /v1/me/player/pause`, `PUT /v1/me/player/play`, `POST /v1/me/player/next`, `POST /v1/me/player/previous`。
  - 一時停止中（`is_playing == false` かつ `item != null`）もカードを表示したまま残し、再生時間カウントのみ停止して Echo Show 5 から再開できるようにしている。
- **UI 仕様**:
  - `MainActivity.kt` の `clock` コンテナ内（`x: 4, y: 146, w: 432, h: 106`）に配置しているため、`StandbyMotion` の焼き付き防止（左右入れ替え）に自動で追従する。
  - カード表示中は時計をコンパクト化（`100` / 高さ `108`、日付 `y: 106`）し、非表示時は元レイアウトへ自動復帰。
  - 再生時間（`1:23 / 3:45`、1時間以上は `h:mm:ss`）と進捗バーは 1 秒ごとにローカル補間で滑らかに更新。
  - 操作ボタンは Android 11 での絵文字化を避けるため文字記号（`|◀`, `❚❚` / `▶`, `▶|`）を使用。

### 4.4 写真スライドショーモード
- **目的**: アバター・「タップして話す」ボタン・Spotify カード・ブランド表示を隠し、写真を全画面背景として流しながら時計と日付だけを表示するシンプルな待受モード。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/ui/SlideshowDeck.kt`（画像一覧・シャッフル・縮小デコード）
  - `app/src/test/java/jp/nuits/echomuse/ui/SlideshowDeckTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`（`buildSlideshowLayout()` / `setSlideshowMode()`）
  - `app/src/main/res/drawable/ic_slideshow.xml`（写真フレームアイコン）
- **切り替え方法**:
  - 待機画面上部の設定（歯車）アイコンの**すぐ左**にスライドショーアイコンを追加（座標: ブランド `40,28,244,54` / 夜間 `292,28,54,54` / スライドショー `358,28,54,54` / 設定 `424,28,54,54`）。タップで通常待機 ⇔ スライドショーを切り替え。
  - スライドショー中は右上（`882,24,54,54`）の半透明（alpha 0.45）の同じアイコンをタップすると通常待機に戻る。
  - モードはメモリ上のみ保持（アプリ再起動で通常待機に戻る）。
- **表示仕様**:
  - `standbyContainer` 内の最前面に全画面（`960×480`）の `slideshowContainer` を重ねるため、通話・セットアップ・設定画面が開いた場合はそれらが自動的に上に表示される。
  - 背景は黒地＋2枚の `ImageView`（`CENTER_CROP`）を重ね、**15秒ごと**に **800ms** のクロスフェードで切り替える。
  - 下部を暗くするグラデーション（透明 → `#33000000` → `#99000000`）を重ね、明るい写真でも白文字が読めるようにしている。
  - 左下に時計（`128`、`42,268,520,150`）と日付（`26`、`48,410,500,44`）。既存の1秒ごとの時計更新で通常待機の時計と同時に更新される。
  - 夜間モード（night dim）は既存の `dimScrimView` がスライドショーの上にも重なるため、通常待機と同じように暗くなる。
  - スライドショー中は焼き付き防止の `StandbyMotion` を停止し、アバター動画の `MediaPlayer`（ハードウェアデコーダ）を解放する。状態更新で `renderStandby()` が呼ばれてもスライドショー中は動画を再開しない。
  - `onPause()` で切り替えタイマーを停止し、`onResume()` で再開。`onDestroy()` でデコード用 Executor を終了。
- **画像の読み込み仕様**:
  - 対象拡張子: `.jpg` / `.jpeg` / `.png` / `.webp`（大文字小文字を区別しない）。
  - シャッフルした順に1周ずつ表示し、周回の境目でも同じ写真が連続しないようにしている。読み込めないファイルは飛ばす。画像が無い場合は黒背景に時計と日付のみ表示。
  - `BitmapFactory.Options` の `inJustDecodeBounds` ＋ `inSampleSize` で `960×480` 目安に縮小デコードし、メモリ使用量を抑える。デコードはバックグラウンドの単一スレッドで行う。
- **画像の保存場所（Git 管理外）**:
  - `/sdcard/Android/data/jp.nuits.echomuse/files/slideshow/`（`context.getExternalFilesDir("slideshow")`）
  - 写真ファイルはリポジトリにコミットしないこと。
  - 画像の追加・入れ替え（Windows PowerShell、モードに入り直すと再読込される）:
    ```powershell
    $adb = 'C:\echo-unlock\platform-tools\adb.exe'
    & $adb shell mkdir -p /sdcard/Android/data/jp.nuits.echomuse/files/slideshow
    # 入れ替える場合は先に既存画像を削除: & $adb shell rm -f /sdcard/Android/data/jp.nuits.echomuse/files/slideshow/*
    & $adb push 'C:\Users\syout\Downloads\AmazonPhotos\.' /sdcard/Android/data/jp.nuits.echomuse/files/slideshow/
    & $adb shell ls /sdcard/Android/data/jp.nuits.echomuse/files/slideshow | wc -l
    ```
  - 初回配置: `C:\Users\syout\Downloads\AmazonPhotos` の 41 枚（すべて `.jpg`）を配置済み。

- **スワイプ操作（送り・戻し）**:
  - 写真スライドショー中に画面を**左へスワイプ**すると次の写真へ、**右へスワイプ**すると1つ前の写真へ、クロスフェードで切り替える。スワイプ後は15秒の自動切り替えタイマーをやり直す。
  - 横方向の移動量が 80px 以上、かつ縦方向の移動量の 1.2 倍を超える場合にスワイプと判定する。`slideshowContainer` の `dispatchTouchEvent()` で監視するだけなので、終了・動画アイコンや Spotify カードのボタンのタップはそのまま効く。
  - `SlideshowDeck` は表示履歴（最大 50 件）と現在位置を保持する。戻ったあとに次へ進むと履歴を順にたどり、履歴の末尾では新しいシャッフル順の写真を追加する。最初の写真で右スワイプしても何も起きない。`reload()` で履歴はクリアされる。
  - 連続スワイプは 300ms のデバウンスと世代番号（`slideshowGeneration`）で制御し、古いデコード結果が後から表示されないようにしている。動作はログタグ `EchoMuseSlideshow` で確認できる。

### 4.5 動画壁紙スライドショーモード
- **目的**: スライドショーモード中に、`neko` サーバー上の MP4 動画をランダムに背景として再生する。時計・日付・Spotify 再生中カードはそのまま動画の上に表示される。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/ui/VideoWallpaperDeck.kt`（`/api/videos` の JSON 解析 `parseVideoListJson()`、連続重複なしシャッフル `VideoWallpaperDeck`、再生時間に応じた切り替え判定 `VideoWallpaperTiming`）
  - `app/src/test/java/jp/nuits/echomuse/ui/VideoWallpaperDeckTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`（`slideshowVideoView` / `slideshowVideoBtn` / `setSlideshowVideoMode()` / `playNextWallpaperVideo()` / `releaseWallpaperVideo()`）
  - `app/src/main/res/drawable/ic_video_wallpaper.xml`（フィルム風の動画アイコン）
- **切り替え方法**:
  - スライドショーモード中、右上の終了アイコン（`882,24,54,54`）の**すぐ左**（`814,24,54,54`）に動画アイコンを表示。タップで写真スライドショー ⇔ 動画壁紙スライドショーを切り替える。
  - 動画モード中はアイコンを alpha 0.85 ＋明るい枠線で強調し、写真モード中は alpha 0.45。再度タップすると写真スライドショーに戻る。
  - 動画／写真の選択はメモリ上のみ保持（アプリ再起動で写真スライドショーから開始）。スライドショーを抜けて入り直した場合は直前の選択を維持する。
- **表示・再生仕様**:
  - `slideshowContainer` 内で、写真用 `ImageView` 2枚の上、暗転グラデーション・時計・日付・Spotify カード・右上ボタンの**下**に `TextureView`（`slideshowVideoView`）を重ねる。動画モード中は写真用 `ImageView` を非表示にし、写真切り替えタイマーを停止する。
  - 動画モードに入るたびに `GET http://192.168.1.5:18890/api/videos` をバックグラウンドで取得し、一覧をシャッフルして再生する。1周ごとに全動画を1回ずつ再生し、周回の境目でも同じ動画が連続しない。
  - `MediaPlayer` で HTTP ストリーミング再生（音声はミュート `setVolume(0, 0)`）。`TextureView` に CENTER_CROP（aspect-fill）の変換を適用し、縦横比の異なる動画でも `960×480` を黒帯なしで埋める。
  - 切り替えタイミング: 15秒以下の短い動画はループ再生して約20秒で次へ、15〜60秒の動画は最後まで再生して次へ、60秒を超える動画は約45秒で次へ（それより前に終われば終了時に次へ）。
  - 再生エラー時は警告ログ（タグ `EchoMuseWallpaper`）を出し、2秒後に次の動画へ進む。一覧取得に失敗・0件の場合は5秒ごとに再取得する。
  - **ハードウェアデコーダの競合回避**: 動画壁紙の開始前に必ずアバター動画（`releaseClip()`）を解放する。写真モードへ戻る・スライドショー終了・待機画面以外（通話・セットアップ）への遷移・`onPause()`・`onDestroy()` では `releaseWallpaperVideo()` で動画壁紙の `MediaPlayer` を解放する。`onResume()` や待機画面への復帰時に、スライドショー＋動画モードのままなら再生を再開する。
- **動画の保存場所と配信サーバー（`neko`）**:
  - SMB パス: `V:\Echo-Muse-assets\EchoShow5_Wallpapers` → `neko` 上の `/home/smbshare/Echo-Muse-assets/EchoShow5_Wallpapers`
  - 初回確認時点: MP4 208 本、合計約 6.9 GB。すべて H.264 Main Profile / Level 3.1 / `960×480` / 30・50・60 fps / 音声なし / `+faststart`。長さは最短 3.4 秒・中央値 約120 秒・最長 190 秒（大半が 60 秒超）。
  - 配信サーバー: `~/echo-muse-media/wallpaper_server.py`（Python 3 標準ライブラリのみの `ThreadingHTTPServer`）
  - systemd ユーザーサービス: `~/.config/systemd/user/echo-muse-wallpapers.service`（`0.0.0.0:18890`、linger 有効なので再起動後も自動起動）
  - `GET /api/videos`: リクエストごとにフォルダを再帰的に走査し、`{"videos": [{"name": "<ファイル名>", "url": "/videos/<URLエンコード済み相対パス>"}]}` を返す。
  - `GET|HEAD /videos/<path>`: `Range: bytes=start-end` に対応（`206 Partial Content`、`Content-Range`、`Accept-Ranges: bytes`、`Content-Type: video/mp4`）。`os.path.realpath` でベースフォルダ外へのアクセスを拒否し、日本語ファイル名やスペースを含むファイル名も扱える。
  - **動画の追加・削除**: Windows から `V:\Echo-Muse-assets\EchoShow5_Wallpapers` に `.mp4` を追加・削除するだけでよい。サーバーの再起動は不要で、Echo Show 5 側も動画モードに入り直すと最新の一覧を取得する。
  - 確認コマンド:
    ```powershell
    ssh NEKO "systemctl --user status echo-muse-wallpapers.service --no-pager"
    curl.exe -s http://192.168.1.5:18890/api/videos
    curl.exe -s -D - -o NUL -H "Range: bytes=0-1023" http://192.168.1.5:18890/videos/kokonae.mp4
    ```

- **スワイプ操作（送り・戻し）**:
  - 動画壁紙スライドショー中に画面を**左へスワイプ**すると次の動画へ、**右へスワイプ**すると1つ前の動画へ切り替える。切り替え時は現在の `MediaPlayer` を解放し、自動切り替えタイマーも新しい動画の準備完了時に設定し直される。
  - 判定条件とタッチ処理は写真スライドショーと共通（左／右スワイプ、80px 以上、横移動が縦移動の 1.2 倍超）。
  - `VideoWallpaperDeck` も表示履歴（最大 50 件）と現在位置を保持する。戻ったあとに自動送りや左スワイプで次へ進むと、履歴を順にたどって同じ動画を再表示する。最初の動画で右スワイプしても何も起きない。動画一覧が変わったとき（`setVideos()`）に履歴はクリアされる。
  - 動作はログタグ `EchoMuseWallpaper`（`swipe left: next video` / `swipe right: previous video`）で確認できる。

---

### 4.6 東京の天気・気温表示（Open-Meteo）

- **目的**: 通常の待機画面とスライドショーモード（写真／動画）の日付の横に、東京の現在の天気と気温を表示する。
- **位置情報について**: Echo Show 5 は GPS 非搭載で、LineageOS 側にも Google の位置情報サービスがないため、端末の位置情報は使わず**東京固定**（緯度 `35.6762`、経度 `139.6503`）とする。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/service/WeatherClient.kt`（`WeatherInfo`、`WeatherClient`、JSON 解析 `parseOpenMeteoJson()`、WMO コードの日本語変換 `describeWmoCode()`）
  - `app/src/test/java/jp/nuits/echomuse/service/WeatherClientTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseUiState.kt`（`weather: WeatherInfo? = null`）
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseService.kt`（`EchoMuseRuntime.startWeather()` / `stopWeather()`）
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`（`latestWeather` / `dateWithWeather()` / `updateClockText()` / `weatherIconRes()`）
  - `app/src/main/res/drawable/ic_weather_*.xml`（天気アイコン 8 種: `sun` / `moon` / `partly_cloudy` / `cloud` / `fog` / `rain` / `snow` / `thunder`）
- **取得仕様**:
  - API: `https://api.open-meteo.com/v1/forecast?latitude=35.6762&longitude=139.6503&current=temperature_2m,weather_code,is_day&timezone=Asia%2FTokyo`（無料・API キー不要）
  - `EchoMuseService.onCreate()` で `WeatherClient` を開始し、`StateFlow<WeatherInfo?>` を `_state.weather` に反映する。`onDestroy()` で停止する。
  - 取得間隔: 成功時は **15 分**ごと、失敗時は **2 分**後に再試行。一時的な失敗では直前の正常値を保持し、一度も取得できていない場合のみ `null`（日付のみ表示）。
  - 気温は四捨五入して整数の °C で保持する。
  - WMO 天気コードの日本語ラベル（ログ出力用。画面には表示しない）: `0` 快晴 / `1, 2` 晴れ / `3` くもり / `45, 48` 霧 / `51, 53, 55, 56, 57` 霧雨 / `61, 63, 65, 66, 67, 80, 81, 82` 雨 / `71, 73, 75, 77, 85, 86` 雪 / `95, 96, 99` 雷雨 / その他 不明。
- **表示仕様**:
  - 通常待機画面の `dateTextView` とスライドショーの `slideshowDateView` に、日付と同じ行で `12月31日 木曜日   [天気アイコン] 4°C` の形式で表示する。日本語の天気名（「霧雨」「晴れ」など）は表示しない。
  - 天気アイコンは既存 UI と同じ白い線画スタイルの 24×24 ベクター drawable。`WeatherClient.kt` の `enum class WeatherIcon`（`SUN` / `MOON` / `PARTLY_CLOUDY` / `CLOUD` / `FOG` / `RAIN` / `SNOW` / `THUNDER`）と `weatherIconFor(code, isDay)` で選ぶ: `0, 1` 昼は太陽・夜は月 / `2` 晴れ時々くもり / `3` くもり（不明コードのフォールバックも） / `45, 48` 霧 / `51..67, 80..82` 雨 / `71..77, 85..86` 雪 / `95..99` 雷雨。
  - `SpannableStringBuilder` ＋ `ImageSpan(drawable, ImageSpan.ALIGN_CENTER)` でアイコンを文字の縦中央に揃えて埋め込む。アイコンの大きさは `(textView.textSize * 1.15).toInt()` px とし、通常待機（26px）・Spotify カード表示時のコンパクト表示（20px）・スライドショー（26px）で自動的に拡縮する。
  - 再描画判定は文字列比較ではなく、日付・天気コード・昼夜・気温・文字サイズをまとめたキー（`dateRenderKey()`）で行う。Spotify カードの表示／非表示で文字サイズが切り替わったときは `renderSpotifyCard()` から `updateClockText()` を呼び、アイコンの大きさをすぐ更新する。
  - `dateTextView` は幅 `410` → `426` に広げ、両方の日付ビューに `maxLines = 1` ＋ `ellipsize = END` を設定。Spotify カード表示時のコンパクト表示（文字サイズ `20`）でも収まる。スライドショー側は幅 `440` のままで、右下の Spotify カード（`x: 500`）とは重ならない。
  - 通常待機画面では `standbyClockContainer` 内にあるため、焼き付き防止の `StandbyMotion` の移動にも追従する。
  - `st.weather` の変化時（`renderState()`）と 1 秒ごとの時計更新（`updateClockText()`）の両方で更新する。
  - 取得結果はログタグ `EchoMuseWeather`（例: `Tokyo weather: 霧雨 4°C (code 51, day=false)`）で確認できる。

---

### 4.7 待機画面のマイクボタン

- `MainActivity.kt` の `talk` は、通常の待機画面では文字を表示しないミントグリーンの円形ボタン。位置は `x: 40, y: 372` で時計の左側に揃え、サイズは `54×54` px、角丸半径は `27` px。中央に `24×24` px のマイクアイコンを配置する。
- アクセシビリティ用の説明（`contentDescription`）には、通常時は「タップして話す」を設定する。
- エラー時（再ペアリング・再接続）とマイク消音時は、メッセージに合わせて幅が広がる `WRAP_CONTENT` のピル型に切り替わる。高さは `54` px、最大幅は `438` px、文字サイズは `17` px、左右の余白は `20` px。通常状態に戻ると円形のマイクボタンに戻る。
- Spotify カード（表示時の下端 `y: 357`）との間隔は `15` px。Spotify カードの表示・非表示にかかわらず同じ位置に配置し、重ならない。


### 4.8 2 段階のローカル音声コマンド（「アレクサ」→「パソコンつけて」→ Wake-on-LAN）
- **目的**: アレクサ時代の「アレクサ、パソコンつけて」による Windows PC の電源オン（Wake-on-LAN）を、Muse を経由せずに復活させる。「Hey Muse」による通常の Muse 会話は従来どおり検出後すぐに開始し、遅延は加えない。
- **使い方**:
  1. 待機中に **「アレクサ」** と言う → Echo Show 5 がローカルコマンド待ち受けモードに入り、短いチャイム（ready チャイム）を鳴らし、セイアの waking モーションを表示する。
  2. **「パソコンつけて」** と言う → neko が判定して WOL を送り、セイアが `SPEAKING` モーションで「パソコンの電源を入れました。」と話し、待機画面に戻る。
  3. コマンドが一致しない・無音・通信エラーの場合も、Muse 通話は開始せず待機画面に戻る。
  4. 待ち受けモード中に「Hey Muse」と言うか、画面のマイクボタン／終了ボタンをタップすると、待ち受けモードを取り消して Muse 通話（または待機）に移る。
- **neko 側サーバー** (`echo-muse-voice-cmd.service`):
  - **アレクサ検出ストリーム** `192.168.1.5:18892`（TCP）: Echo Show 5 が待機中のマイク音声（16 kHz / 16-bit / モノラル PCM）を送り続ける。
    - openWakeWord 0.4.0 の `alexa_v0.1.onnx`（ONNX Runtime）に 1280 サンプル（80 ms）ずつ入力し、スコアが **0.15** 以上で `WAKE\n` を返す（しきい値は環境変数 `OWW_THRESHOLD` で変更可）。
    - openWakeWord の alexa モデルは英語の「Alexa」向けで、日本語読みの「アレクサ」ではスコアが低め（実機での発話で約 0.19〜0.21、無音・アレクサ以外の音声では 0.000〜0.068）だったため、しきい値を 0.5 から 0.15 に下げた。そのため同じストリームを Vosk（`vosk-model-small-ja-0.22`）にも流し、発話途中の partial 結果が「アレクサ」相当（「歩く さあ」「クリック さあ」「あれくさ」など、このモデルでの書き起こし）で、その発話が呼びかけだけ（短い）の場合にも `WAKE\n` を返す。
    - 発火後は約 2.5 秒のクールダウンを置き、`model.reset()` する。接続ごと・約 30 秒ごとにピーク RMS とピークスコアをログに出す。
  - **HTTP** `192.168.1.5:18891`:
    - `GET /health` → `{"ok": true, "wake_port": 18892, "wake_model": "alexa_v0.1", "vosk_model": "vosk-model-small-ja-0.22", "wol_mac": "04:7C:16:D4:9D:82"}`
    - `POST /api/local-command` → 待ち受けモードで録った 16 kHz PCM（WAV 可）を Vosk で 1 回だけ認識する。「アレクサ」は不要。PC を指す語（パソコン・PC・ピーシー・デスクトップ）と起動の意図（つけて・起動・電源・オン・立ち上げ・入れて など）の両方を含み、停止の語（消して・切って・シャットダウン・オフ・止めて など）を含まない場合に WOL を `04:7C:16:D4:9D:82` へ送り、`{"matched": true, "command": "wol_pc", "reply": "パソコンの電源を入れました。", ...}` を返す。
    - `POST /api/wol` → WOL マジックパケットを直接送る。旧 `POST /api/voice-command` も残している。
- **Echo Muse 側**:
  - `AlexaWakeStreamClient`: 待機中（Muse 通話中でない・マイク消音でない・ウェイクワードテスト中でない・ローカルコマンド待ち受け／確認音声の再生中でない）だけ、24 kHz のマイクフレームを 16 kHz に変換して `18892` へ送る。送信は専用スレッドと上限付きキューで行い、音声スレッドや「Hey Muse」検出を止めない。切断時はバックオフ付きで再接続し、失敗しても Muse には影響しない。
  - `LocalCommandRecorder`: `WAKE` を受けたら、直前の約 300 ms を含めて録音を始める。最大 **6.5 秒**。**5.5 秒**以内に発話が始まらなければその時点で終え、録れた音声はそのまま送る（無音でも捨てない）。発話が始まったら約 680 ms の無音、または 6.5 秒で終える。安全タイマーは 7.0 秒。
  - 表示: ローカルコマンドの録音中はステータスに **「聴いています…」**、`/api/local-command` の応答待ちには **「確認中…」** を出す（通常の Muse 通話の接続時は従来どおり「接続中」）。
  - 録音した音声を `POST /api/local-command` に送り、結果に応じて返答再生または待機復帰を行う。
- **「セイア」による Muse 通話の開始**:
  - 「Hey Muse」に加えて、待機中に **「セイア」**（「ねぇセイア」「セイアちゃん」「セイア、おはよう」も可）と言うと Muse 通話を開始する。端末上の「Hey Muse」検出はそのまま残し、遅延は加えない。
  - neko は同じ `:18892` ストリームを、`せいや` を含む文法付きの Vosk 認識器にも流す。`vosk-model-small-ja-0.22` の語彙に「セイア」は無く、通常の認識では「山 や」「茶」「千 夜」などになるため。文法側では「セイア」は `せいや` になる（「聖夜」も `せいや`）。
  - `せいや` が単独、または「ねぇ」の直後、「ちゃん」「おはよう」の直前にあるときだけ `WAKE_MUSE\n` を返す。`せいか`・`生活`（`せいかつ`）・`いや`・`おはようございます`・`明日の天気は？`・`パソコンつけて`・`アレクサ`・`ヘイミューズ` では返さない。
  - 「アレクサ」は従来どおり `WAKE\n` のままで、`WAKE_MUSE` とは別。発火後は約 2.5 秒のクールダウンを置き、認識器をリセットする。
  - Echo Muse は `WAKE_MUSE` を受けると、「Hey Muse」と同じ `startVoiceCall(wakeGeneration = …)` で Muse 通話を始める。通話中・ローカルコマンド待ち受け中・マイク消音中・ウェイクワードテスト中・待機画面以外・ウェイクワード無効のときは無視する。通話中は `:18892` への送信を通常の通話と同じく止める。
  - 「アレクサ」によるローカル WOL コマンドは、現在も開発・テスト中。

- **制約**: 待機中のマイク音声は LAN 内の neko に常時ストリームされる。日本語の「アレクサ」検出は Vosk の書き起こしに依存するため、言い方によって検出できない場合がある。

---

### 4.9 Muse の能動的な返答の読み上げ

- 制御リンクの接続中は Main と登録済みサイドチャットを購読する。
- 待機中に完成した Muse の返答を受信すると、該当チャットで会話モードを開始し、既存の Irodori-TTS で読み上げる。
- 通話中に観測した返答と、同じメッセージ ID の重複通知は読み上げない。購読が切れた場合は再接続を試みる。
- 通話を開始できない場合は読み上げのみを試みる。重複判定はアプリの実行中に保持する。
- 実装は `ProactiveChatMonitor.kt` と `EchoMuseService.kt`、判定の単体テストは `ProactiveReplyGateTest.kt`。

### 4.10 Home Assistant 電力表示（Windows / Steam Machine / Ubuntu / PS5）

- **目的**: 自宅サーバー `192.168.1.5` の Home Assistant で取得している4機器（Windows PC、Steam Machine、Ubuntu サーバー、PS5）の瞬時電力を、通常待機画面に表示する。
- **関連ファイル**:
  - `app/src/main/java/jp/nuits/echomuse/service/HomeAssistantPowerClient.kt`（`HomePowerInfo`、`HomeAssistantPowerClient`、JSON 解析 `parsePowerStateJson()` / `parseHomeAssistantPowerConfig()`、表示整形 `formatWatts()`）
  - `app/src/test/java/jp/nuits/echomuse/service/HomeAssistantPowerClientTest.kt`
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseUiState.kt`（`homePower: HomePowerInfo? = null`）
  - `app/src/main/java/jp/nuits/echomuse/service/EchoMuseService.kt`（`EchoMuseRuntime.startHomePower()` / `stopHomePower()`）
  - `app/src/main/java/jp/nuits/echomuse/ui/MainActivity.kt`（待機画面の電力カード `powerCard` / `renderPowerCard()`）
  - `app/src/main/java/jp/nuits/echomuse/ui/StandbyMotion.kt`（焼き付き防止の左右入れ替えに電力カードも追従）
- **取得仕様**:
  - `GET http://192.168.1.5:8123/api/states/<entity_id>` を機器ごとに取得し、`Authorization: Bearer <長期アクセストークン>` を付ける。LAN 内 HTTP のため既存の `android:usesCleartextTraffic="true"` を利用する。
  - 取得間隔: 成功時は **3 秒**ごと、失敗時は **5 秒**後に再試行。通話中はポーリングを止め、1 秒ごとに再開可能か確認する。設定ファイルは未配置時に 5 秒ごとに確認する。一時的な失敗では直前の正常値を保持し、一度も取得できていない場合のみ非表示。
  - `state` が数値でない場合（`unavailable` / `unknown` 等）はその機器だけ `-- W` 表示。`unit_of_measurement` が `kW` のセンサーは W に換算する。
  - 取得結果はログタグ `EchoMusePower`（例: `power W: windows=123 steam=45 ubuntu=12 ps5=--`）で確認できる。トークンはログに出力しない。
- **認可ファイル配置仕様（Git 管理外）**:
  - アプリ専用領域 `files/home_assistant_config.json` に以下の形式で配置する。`base_url` は省略可（既定 `http://192.168.1.5:8123`）。エンティティ ID は Home Assistant の Web UI で表示している電力センサーのものに置き換えること:
    ```json
    {
      "base_url": "http://192.168.1.5:8123",
      "token": "<Home Assistant の長期アクセストークン>",
      "entities": {
        "windows": "sensor.<windows電力センサー>",
        "steam_machine": "sensor.<steam_machine電力センサー>",
        "ubuntu": "sensor.<ubuntu電力センサー>",
        "ps5": "sensor.<ps5電力センサー>"
      }
    }
    ```
  - 長期アクセストークンは Home Assistant のプロフィール画面（セキュリティ → 長期アクセストークン）で作成する。トークンをリポジトリにコミットしないこと。
  - ADB での配置例（Windows PowerShell）:
    ```powershell
    Get-Content -LiteralPath 'C:\path\to\home_assistant_config.json' -Raw |
      & 'C:\echo-unlock\platform-tools\adb.exe' shell run-as jp.nuits.echomuse sh -c 'cat > files/home_assistant_config.json'
    ```
  - クライアントは `home_assistant_config.json` の更新日時・サイズ変化を検知して自動再読込するため、配置後にアプリ再ビルドは不要。ファイルが無い・不完全な場合は電力カードを表示しない。
- **UI 仕様**:
  - 通常待機画面のマイクボタン（`40,372,54,54`）の右隣（`110,372,365,54`）に、Spotify カードと同じ半透明カードで4列（Windows / Steam / Ubuntu / PS5、各列幅 `91`、ラベル `11px`・値 `18px` 太字、`123 W` 形式）を表示する。
  - 焼き付き防止の `StandbyMotion` 左右入れ替えではマイクボタンと同じ移動で右側へ移る。夜間モード時は Spotify カードと同じく alpha `0.72`。
  - スライドショーモード中は表示しない（スライドショー全面表示の下に隠れる）。

---

## 5. カスタムコミット履歴（`9ec27fd..HEAD`）

| コミット | 内容 |
|---|---|
| `1f9e16f` | `feat: replace Echo Muse voice playback with local SBV2 TTS (neko)` |
| `5ff9d88` | `fix: preserve 4-arg CallCoordinator constructor for unit tests` |
| `72f0389` | `fix: align CallCoordinator secondary constructor parameter order` |
| `65d8cc6` | `feat: switch local TTS backend to Irodori-TTS server on neko` |
| `2c2a5f5` | `fix: support streaming WAV headers with 0xFFFFFFFF data size from irodori-server` |
| `adafee7` | `feat: add custom Yurizono Seia 2D pixel art avatar with animated states` |
| `5f5357b` | `chore: upgrade Seia pixel art avatar clips to 30fps with snappier timing` |
| `48830f1` | `feat: display Spotify currently playing track and artwork on standby screen` |
| `f71b6ca` | `feat: show live elapsed and total track time on Spotify standby card` |
| `884ea6a` | `feat: add Spotify playback controls (previous, play/pause, next) to standby card` |
| `305d86f` | `docs: add custom environment, build, ADB install, and feature specification` |
| `55bbeed` | `feat: add photo slideshow mode with clock and date display` |
| `7698552` | `feat: show Spotify Now Playing card in slideshow mode` |
| `f814656` | `chore: tune Spotify polling interval to 3s active / 5s idle` |
| `529c554` | `feat: allow entering slideshow mode from the Muse suspended screen` |
| `7409ab8` | `機能追加: neko配信によるMP4動画壁紙スライドショーモードを実装` |
| `c799509` | `機能追加: 写真・動画スライドショーに左右スワイプでの送り・戻し操作を追加` |
| `a537ad6` | `機能追加: Open-Meteoによる東京の天気・気温表示を待機画面とスライドショーに追加` |
| `66ecf77` | `改善: 天気表示を日本語テキストからベクターアイコン＋気温に変更` |
| `907f5c7` | `機能追加: セイアの待機モーション4種（お茶・読書・うとうと・小鳥）と待機中の自動ローテーションを追加` |
| `b89882e` | `機能追加: セイアの待機モーションを夜間モード・Spotify再生・時間帯に連動させる` |
| `a7dc9ae` | `改善: 待機画面の「タップして話す」ボタンを内容に合わせた幅のコンパクトなピル型に変更` |
| `9225374` | `改善: 待機画面の通話ボタンをマイクアイコンのみの円形ボタンに変更` |
| `2e5b521` | `機能追加: ウェイクワード後の「パソコンつけて」をnekoで判定しMuseを介さずWake-on-LANでPCを起動する機能を追加` |
| `5a93d6b` | `機能変更: 「アレクサ、パソコンつけて」を待機中の発話検出で判定する方式に変更し、Hey Museの通話開始を遅延なしに戻す` |
| `8aa3b4b` | `機能追加: 照度センサーで消灯・点灯を検知してお休みモードを自動切り替えする` |
| `4eeba5a` | `機能変更: 「アレクサ」でローカルコマンド待ち受けに入り「パソコンつけて」でWake-on-LANを送る2段階方式に変更` |
| `ec5e52c` | `修正: ローカルコマンド待ち受け中は「聴いています…」を表示し、聞き取り時間を5.5秒／6.5秒に延長` |
| `d86d59f` | `機能追加: 「セイア」で Muse 通話を開始できるようにする` |
| `f4a3219` | `修正: Museの返答生成中とSeiaの音声合成・再生中に無音で通話が終了しないようにする` |
| `f268ccf` | `修正: Muse側から通話が終了した場合もSeiaの音声を最後まで再生する` |
| `02f9534` | `機能追加: Seiaの返答が終わった後に同じチャットで聞き取りを自動継続する` |
| `770ad70` | `機能改善: Seiaの音声合成を先行実行しストリーミング再生で読み上げ開始を高速化` |
| `0a58b8e` | `機能追加: セイアとアレクサのウェイクワードを端末内で検出する` |
| `684b6ff` | `診断追加: ウェイクワードの入力レベルと検出スコアを確認する` |
| `9964c01` | `精度改善: 本人音声でセイアとアレクサを再学習` |
| （本コミット） | `機能追加: Muse の能動的な返答を会話モードで読み上げる` |

---

## 6. 今後の作業・注意点

- **GitHub への push**: 上記コミット群はまだローカル `main` にのみ存在。公開／同期する場合は `git push origin main` を実行する。
- **ユニットテスト**: 新機能追加時は必ず `.\gradlew.bat :app:testDebugUnitTest` で全件通過を確認してからインストールすること（天気アイコン化の時点で 94 件すべて通過）。
- **`neko` の再起動対策**: まだの場合は `ssh NEKO` で `sudo loginctl enable-linger neko` を実行しておくと、サーバー再起動後も `irodori-tts.service` が自動起動する。




# Private endpoint configuration

Endpoint addresses and credentials are loaded from `files/private_endpoints.json` in the app-private directory. They are never read from APK assets. The repository copy `private_endpoints.json` is ignored by Git and must remain private.

Create the file locally with the fields you use. The following values are placeholders.

```json
{
  "tts_url": "https://tts.example/v1/audio/speech",
  "tts_token": "<new TTS token>",
  "home_assistant_base_url": "https://home-assistant.example:8123",
  "voice_command_url": "https://voice.example/api/voice-command",
  "local_command_url": "https://voice.example/api/local-command",
  "alexa_host": "wake.example",
  "video_base_url": "https://video.example"
}
```

Use TLS or a trusted encrypted network for credentials and audio. Rotate any token previously committed to Git on the server and update the local file. The Home Assistant token and entities remain in the separate app-private `files/home_assistant_config.json`. Set its `base_url` explicitly or use `home_assistant_base_url` above.

For a debuggable build on a trusted USB-connected device, this Python command sends the local file to the app without putting its contents in the command line. Run it from the repository root with `adb` on PATH.

```powershell
@'
import pathlib
import subprocess

settings = pathlib.Path("private_endpoints.json").read_bytes()
subprocess.run(
    ["adb", "shell", "-T", "run-as jp.nuits.echomuse sh -c 'umask 077; mkdir -p files; cat > files/private_endpoints.json'"],
    input=settings, check=True,
)
'@ | python -
```

Restart the app after provisioning. Android release builds normally do not support `run-as`. Provision those through an authorized private configuration mechanism. Do not place credentials in the APK, source tree, or shared storage.

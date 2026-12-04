//! ytm-rs: Android's MediaSession. The session, its notification and the playback
//! service live on the Java side (io.github.zyd93.enormeer.Bridge and
//! PlaybackService); this sends them what plays and hears the buttons back through
//! `Bridge.nativeMediaEvent`: the notification's, the lock screen's, a headset's,
//! Bluetooth's, Android Auto's and a watch's.

use std::sync::Mutex;
use std::time::Duration;

use jni::objects::{GlobalRef, JClass, JObject, JValue};
use jni::sys::{jint, jlong};
use jni::{JNIEnv, JavaVM};

use crate::{LoopStatus, MediaControlEvent, MediaMetadata, MediaPlayback, MediaPosition, PlatformConfig, SeekDirection};

#[derive(Debug)]
pub struct Error(String);

impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> Result<(), std::fmt::Error> {
        f.write_str(&self.0)
    }
}

impl std::error::Error for Error {}

impl From<jni::errors::Error> for Error {
    fn from(e: jni::errors::Error) -> Self {
        Error(e.to_string())
    }
}

type Handler = Box<dyn Fn(MediaControlEvent) + Send>;
static HANDLER: Mutex<Option<Handler>> = Mutex::new(None);
static CLASS: Mutex<Option<GlobalRef>> = Mutex::new(None);

pub struct MediaControls;

fn call(name: &str, sig: &str, args: &dyn Fn(&mut JNIEnv) -> Result<Vec<JObject<'static>>, jni::errors::Error>, prims: &[JValue]) -> Result<(), Error> {
    let ctx = ndk_context::android_context();
    // SAFETY: the process's JavaVM and the activity's global reference, valid for its life.
    let vm = unsafe { JavaVM::from_raw(ctx.vm().cast()) }?;
    let mut env = vm.attach_current_thread()?;
    // In a local frame: the thread (android_main) never returns to Java, so the strings a
    // call makes would otherwise pile up.
    let result = env.with_local_frame(16, |env| -> Result<(), jni::errors::Error> {
        let mut class = CLASS.lock().unwrap();
        if class.is_none() {
            let act = unsafe { JObject::from_raw(ctx.context().cast()) };
            let loader = env.call_method(&act, "getClassLoader", "()Ljava/lang/ClassLoader;", &[])?.l()?;
            let name = env.new_string("io.github.zyd93.enormeer.Bridge")?;
            let c = env.call_method(&loader, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;", &[JValue::Object(&name)])?.l()?;
            *class = Some(env.new_global_ref(c)?);
        }
        let class: &JClass = class.as_ref().unwrap().as_obj().into();
        let act = unsafe { JObject::from_raw(ctx.context().cast()) };
        let objs = args(env)?;
        let mut all = vec![JValue::Object(&act)];
        all.extend(objs.iter().map(JValue::Object));
        all.extend_from_slice(prims);
        env.call_static_method(class, name, sig, &all)?;
        Ok(())
    });
    if result.is_err() && env.exception_check().unwrap_or(false) {
        let _ = env.exception_describe();
        let _ = env.exception_clear();
    }
    result.map_err(Into::into)
}

fn millis(p: &Option<MediaPosition>) -> jlong {
    p.as_ref().map_or(-1, |p| p.0.as_millis() as jlong)
}

impl MediaControls {
    pub fn new(_config: PlatformConfig) -> Result<Self, Error> {
        Ok(Self)
    }

    pub fn attach<F>(&mut self, event_handler: F) -> Result<(), Error>
    where
        F: Fn(MediaControlEvent) + Send + 'static,
    {
        *HANDLER.lock().unwrap() = Some(Box::new(event_handler));
        Ok(())
    }

    pub fn detach(&mut self) -> Result<(), Error> {
        *HANDLER.lock().unwrap() = None;
        call("mediaStop", "(Ljava/lang/Object;)V", &|_| Ok(vec![]), &[])
    }

    pub fn set_playback(&mut self, playback: MediaPlayback) -> Result<(), Error> {
        let (state, at) = match playback {
            MediaPlayback::Stopped => (0, -1),
            MediaPlayback::Paused { progress } => (1, millis(&progress)),
            MediaPlayback::Playing { progress } => (2, millis(&progress)),
        };
        call("mediaPlayback", "(Ljava/lang/Object;IJ)V", &|_| Ok(vec![]), &[JValue::Int(state), JValue::Long(at)])
    }

    pub fn set_metadata(&mut self, m: MediaMetadata) -> Result<(), Error> {
        let strings = [m.title.unwrap_or(""), m.artist.unwrap_or(""), m.album.unwrap_or(""), m.cover_url.unwrap_or("")].map(str::to_owned);
        let duration = m.duration.map_or(-1, |d| d.as_millis() as jlong);
        call(
            "mediaMetadata",
            "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)V",
            &|env| strings.iter().map(|s| env.new_string(s).map(|j| JObject::from(j))).map(|r| r.map(|o| unsafe { JObject::from_raw(o.into_raw()) })).collect(),
            &[JValue::Long(duration)],
        )
    }

    /// The app's own volume; Android's session uses the system's stream volume.
    pub fn set_volume(&mut self, _volume: f64) -> Result<(), Error> {
        Ok(())
    }

    pub fn set_shuffle(&mut self, shuffle: bool) -> Result<(), Error> {
        call("mediaShuffle", "(Ljava/lang/Object;Z)V", &|_| Ok(vec![]), &[JValue::Bool(shuffle as u8)])
    }

    pub fn set_loop_status(&mut self, loop_status: LoopStatus) -> Result<(), Error> {
        let mode = match loop_status {
            LoopStatus::None => 0,
            LoopStatus::Track => 1,
            LoopStatus::Playlist => 2,
        };
        call("mediaRepeat", "(Ljava/lang/Object;I)V", &|_| Ok(vec![]), &[JValue::Int(mode)])
    }

    pub fn seeked(&mut self, _position: Duration) -> Result<(), Error> {
        Ok(())
    }
}

/// A button from the media session: 0 play, 1 pause, 2 toggle, 3 next, 4 previous,
/// 5 stop, 6 seek to `arg` ms, 7 forward `arg` ms, 8 back `arg` ms, 9 shuffle (`arg`
/// 0/1), 10 repeat (`arg` 0 none, 1 track, 2 playlist), 11 raise, 12 quit.
#[no_mangle]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeMediaEvent(_: JNIEnv, _: JClass, kind: jint, arg: jlong) {
    let ms = Duration::from_millis(arg.max(0) as u64);
    let ev = match kind {
        0 => MediaControlEvent::Play,
        1 => MediaControlEvent::Pause,
        2 => MediaControlEvent::Toggle,
        3 => MediaControlEvent::Next,
        4 => MediaControlEvent::Previous,
        5 => MediaControlEvent::Stop,
        6 => MediaControlEvent::SetPosition(MediaPosition(ms)),
        7 => MediaControlEvent::SeekBy(SeekDirection::Forward, ms),
        8 => MediaControlEvent::SeekBy(SeekDirection::Backward, ms),
        9 => MediaControlEvent::SetShuffle(arg != 0),
        10 => MediaControlEvent::SetLoopStatus(match arg {
            1 => LoopStatus::Track,
            2 => LoopStatus::Playlist,
            _ => LoopStatus::None,
        }),
        11 => MediaControlEvent::Raise,
        12 => MediaControlEvent::Quit,
        _ => return,
    };
    if let Some(h) = HANDLER.lock().unwrap().as_ref() {
        h(ev);
    }
}

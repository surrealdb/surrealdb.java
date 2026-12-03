use std::collections::BTreeMap;
use std::hash::{DefaultHasher, Hash, Hasher};
use std::ptr::null_mut;
use std::str::FromStr;

use crate::with_env_body;
use chrono::DateTime;
use jni::objects::{JClass, JLongArray, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring};
use jni::EnvUnowned;
use rust_decimal::Decimal;
use surrealdb::types::{
    f16, Array, BigDecimal, Date, Datetime, Duration, File, Interval, Number, Object, Set, Table,
    Time, Timestamp, ToSql, Uuid, Value,
};

use crate::error::SurrealError;
use crate::{
    create_instance, get_long_array, get_rust_string, get_value_instance, get_value_mut_instance,
    new_string, take_instances, JniTypes,
};

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newNone<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jlong {
    create_instance(Value::None, JniTypes::ValueMut)
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newNull<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jlong {
    create_instance(Value::Null, JniTypes::ValueMut)
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newString<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    s: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let s = get_rust_string!(env, s, || 0);
        let value = Value::String(s);
        create_instance(value, JniTypes::ValueMut)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newLong<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    l: jlong,
) -> jlong {
    let value = Value::Number(Number::Int(l));
    JniTypes::new_value_mut(value)
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newDouble<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    d: jdouble,
) -> jlong {
    let value = Value::Number(Number::Float(d));
    JniTypes::new_value_mut(value)
}

// Sized number constructors (SurrealDB 4.0). The Java side validates the range of every argument
// before calling in, so the narrowing casts below never lose information.

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newI8<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    i: jint,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::I8(i as i8)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newU8<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    i: jint,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::U8(i as u8)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newI16<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    i: jint,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::I16(i as i16)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newU16<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    i: jint,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::U16(i as u16)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newI32<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    i: jint,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::I32(i)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newU32<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    l: jlong,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::U32(l as u32)))
}

/// `bits` carries the 64 bits of the unsigned value (the Java `long` is read as unsigned).
#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newU64<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    bits: jlong,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::U64(bits as u64)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newF16<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    f: jfloat,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::F16(f16::from_f32(f))))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newF32<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    f: jfloat,
) -> jlong {
    JniTypes::new_value_mut(Value::Number(Number::F32(f)))
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newBoolean<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    b: jboolean,
) -> jlong {
    let value = Value::Bool(b);
    JniTypes::new_value_mut(value)
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newDecimal<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    s: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let s = get_rust_string!(env, s, || 0);
        let d = match Decimal::from_str(&s) {
            Ok(d) => d,
            Err(e) => return SurrealError::SurrealDBJni(e.to_string()).exception(env, || 0),
        };
        let value = Value::Number(Number::Decimal(d));
        JniTypes::new_value_mut(value)
    })
}

/// An arbitrary-precision decimal (the SurrealDB 4.0 `bigdecimal` kind), parsed from positional
/// or exponent notation.
#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newBigDecimal<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    s: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let s = get_rust_string!(env, s, || 0);
        let d = match BigDecimal::from_str(&s) {
            Ok(d) => d,
            Err(e) => return SurrealError::SurrealDBJni(e.to_string()).exception(env, || 0),
        };
        JniTypes::new_value_mut(Value::Number(Number::BigDecimal(Box::new(d))))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newDuration<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    seconds: jlong,
    nanos: jint,
) -> jlong {
    with_env_body!(env, env, {
        // SurrealDB durations are unsigned. Reject negative values rather than letting
        // the cast to u64 wrap them into a huge positive duration.
        if seconds < 0 || !(0..1_000_000_000).contains(&nanos) {
            return SurrealError::SurrealDBJni(format!(
                "SurrealDB durations cannot be negative (seconds={seconds}, nanos={nanos})"
            ))
            .exception(env, || 0);
        }
        let value = Value::Duration(Duration::new(seconds as u64, nanos as u32));
        JniTypes::new_value_mut(value)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newDatetime<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    seconds: jlong,
    nanos: jlong,
) -> jlong {
    with_env_body!(env, env, {
        if let Some(d) = DateTime::from_timestamp(seconds, nanos as u32) {
            let value = Value::Datetime(Datetime::from(d));
            JniTypes::new_value_mut(value)
        } else {
            SurrealError::SurrealDBJni(format!(
                "Can't create the Datetime from seconds: {seconds}, nanos: {nanos}"
            ))
            .exception(env, || 0)
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newDate<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    epoch_day: jlong,
) -> jlong {
    with_env_body!(env, env, {
        // `from_finite_days` also refuses the first and last day of the range, which stand for
        // -infinity and infinity, so a written date never reads back as an infinity.
        match i32::try_from(epoch_day)
            .ok()
            .and_then(Date::from_finite_days)
        {
            Some(d) => JniTypes::new_value_mut(Value::Date(d)),
            None => SurrealError::SurrealDBJni(format!(
                "The date at epoch day {epoch_day} is outside the range SurrealDB supports"
            ))
            .exception(env, || 0),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newTime<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    nano_of_day: jlong,
) -> jlong {
    with_env_body!(env, env, {
        match u64::try_from(nano_of_day).ok().and_then(Time::from_nanos) {
            Some(t) => JniTypes::new_value_mut(Value::Time(t)),
            None => SurrealError::SurrealDBJni(format!(
                "Can't create the Time from {nano_of_day} nanoseconds"
            ))
            .exception(env, || 0),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newTimestamp<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    seconds: jlong,
    nanos: jlong,
) -> jlong {
    with_env_body!(env, env, {
        // Like dates, the first and last instants of the range stand for the infinities and
        // are refused.
        match u32::try_from(nanos)
            .ok()
            .and_then(|n| Timestamp::from_finite_parts(seconds, n))
        {
            Some(t) => JniTypes::new_value_mut(Value::Timestamp(t)),
            None => SurrealError::SurrealDBJni(format!(
                "Can't create the Timestamp from seconds: {seconds}, nanos: {nanos}"
            ))
            .exception(env, || 0),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newInterval<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    months: jint,
    days: jint,
    micros: jlong,
) -> jlong {
    create_instance(
        Value::Interval(Interval::new(months, days, micros)),
        JniTypes::ValueMut,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newId<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_instance!(env, ptr, || 0);
        if let Value::RecordId(record_id) = value.as_ref() {
            // Extract just the key part from the RecordId, not the whole RecordId with empty table
            let key_value = match &record_id.key {
                surrealdb::types::RecordIdKey::Number(n) => Value::Number(Number::Int(*n)),
                surrealdb::types::RecordIdKey::String(s) => Value::String(s.clone()),
                surrealdb::types::RecordIdKey::Uuid(u) => Value::Uuid(*u),
                surrealdb::types::RecordIdKey::Array(a) => Value::Array(a.clone()),
                surrealdb::types::RecordIdKey::Object(o) => Value::Object(o.clone()),
                surrealdb::types::RecordIdKey::Range(_) => {
                    return SurrealError::SurrealDBJni(
                        "Range-based IDs are not supported for Id serialization".to_string(),
                    )
                    .exception(env, || 0);
                }
            };
            return JniTypes::new_value_mut(key_value);
        }
        SurrealError::NullPointerException("ID").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newUuid<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    s: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let s = get_rust_string!(env, s, || 0);
        if let Ok(uuid) = Uuid::from_str(&s) {
            let value = Value::Uuid(uuid);
            return create_instance(value, JniTypes::ValueMut);
        }
        SurrealError::NullPointerException("Uuid").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newRecordId<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_instance!(env, ptr, || 0);
        if matches!(value.as_ref(), Value::RecordId(_)) {
            return JniTypes::new_value_mut(value.as_ref().clone());
        }
        SurrealError::NullPointerException("RecordId").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newGeometry<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_instance!(env, ptr, || 0);
        if matches!(value.as_ref(), Value::Geometry(_)) {
            // Clone (not move) so the Java Geometry stays valid and reusable.
            return JniTypes::new_value_mut(value.as_ref().clone());
        }
        SurrealError::NullPointerException("Geometry").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newArray<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_instance!(env, ptr, || 0);
        if matches!(value.as_ref(), Value::Array(_)) {
            return JniTypes::new_value_mut(value.as_ref().clone());
        }
        SurrealError::NullPointerException("Array").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newArrayOf<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptrs: JLongArray<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let ptrs = get_long_array!(env, &ptrs, || 0);
        let values = take_instances!(env, ptrs, crate::ValueMutHandle, JniTypes::ValueMut, || 0);
        let value = Value::Array(Array::from(values));
        JniTypes::new_value_mut(value)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newSetOf<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptrs: JLongArray<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let ptrs = get_long_array!(env, &ptrs, || 0);
        let values = take_instances!(env, ptrs, crate::ValueMutHandle, JniTypes::ValueMut, || 0);
        JniTypes::new_value_mut(Value::Set(Set::from(values)))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newObject<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_instance!(env, ptr, || 0);
        if matches!(value.as_ref(), Value::Object(_)) {
            return JniTypes::new_value_mut(value.as_ref().clone());
        }
        SurrealError::NullPointerException("Object").exception(env, || 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newObjectOf<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptrs: JLongArray<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let ptrs = get_long_array!(env, &ptrs, || 0);
        let entries = take_instances!(
            env,
            ptrs,
            crate::KeyValueMutHandle,
            JniTypes::KeyValueMutEntry,
            || 0
        );
        let map: BTreeMap<_, _> = entries.into_iter().collect();
        let value = Value::Object(Object::from(map));
        create_instance(value, JniTypes::ValueMut)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newFile<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    bucket: JString<'local>,
    key: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let bucket = get_rust_string!(env, bucket, || 0);
        let key = get_rust_string!(env, key, || 0);
        let value = Value::File(File::new(bucket, key));
        JniTypes::new_value_mut(value)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_newTable<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    name: JString<'local>,
) -> jlong {
    with_env_body!(env, env, {
        let name = get_rust_string!(env, name, || 0);
        let value = Value::Table(Table::new(name));
        JniTypes::new_value_mut(value)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_copy<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    with_env_body!(env, env, {
        let value = get_value_mut_instance!(env, ptr, || 0);
        // Clone (not move) so the original ValueMut stays valid and reusable.
        JniTypes::new_value_mut(value.clone())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_toString<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jstring {
    with_env_body!(env, env, {
        let value = get_value_mut_instance!(env, ptr, null_mut);
        new_string!(env, value.to_sql(), null_mut)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_hashCode<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jint {
    with_env_body!(env, env, {
        let value = get_value_mut_instance!(env, ptr, || 0);
        let mut hasher = DefaultHasher::new();
        value.hash(&mut hasher);
        let hash64 = hasher.finish();
        (hash64 & 0xFFFFFFFF) as jint
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_equals<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ptr1: jlong,
    ptr2: jlong,
) -> jboolean {
    with_env_body!(env, env, {
        let v1 = get_value_mut_instance!(env, ptr1, || false as jboolean);
        let v2 = get_value_mut_instance!(env, ptr2, || false as jboolean);
        v1.eq(v2) as jboolean
    })
}

#[no_mangle]
pub extern "system" fn Java_com_surrealdb_ValueMut_deleteInstance<'local>(
    _env: jni::EnvUnowned<'local>,
    _class: jni::objects::JClass<'local>,
    ptr: jni::sys::jlong,
) {
    JniTypes::release_value_mut(ptr);
}

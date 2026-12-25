// MPU6050: acceleration and turning speed on I2C.
#pragma once
#include <Wire.h>
#define MPU6050_ADDRESS_AD0_LOW 0x68
#define MPU6050_ADDRESS_AD0_HIGH 0x69
#define MPU6050_GYRO_FS_250 0
#define MPU6050_GYRO_FS_500 1
#define MPU6050_GYRO_FS_1000 2
#define MPU6050_GYRO_FS_2000 3
#define MPU6050_ACCEL_FS_2 0
#define MPU6050_ACCEL_FS_4 1
#define MPU6050_ACCEL_FS_8 2
#define MPU6050_ACCEL_FS_16 3
class MPU6050 {
    uint8_t at;
    void put(uint8_t r, uint8_t v) { Wire.beginTransmission(at); Wire.write(r); Wire.write(v); Wire.endTransmission(); }
    void get(uint8_t r, uint8_t n) { Wire.beginTransmission(at); Wire.write(r); Wire.endTransmission(false); Wire.requestFrom(at, n); }
    int16_t two() { uint8_t h = Wire.read(); return h << 8 | (uint8_t)Wire.read(); }
public:
    MPU6050(uint8_t address = 0x68) : at(address) { }
    void initialize() { Wire.begin(); put(0x6B, 1); put(0x1B, 0); put(0x1C, 0); }
    bool testConnection() { get(0x75, 1); return Wire.read() == 0x68; }
    void setSleepEnabled(bool on) { put(0x6B, on ? 0x41 : 1); }
    void setFullScaleGyroRange(uint8_t r) { put(0x1B, r << 3); }
    void setFullScaleAccelRange(uint8_t r) { put(0x1C, r << 3); }
    void setDLPFMode(uint8_t m) { put(0x1A, m); }
    void setRate(uint8_t r) { put(0x19, r); }
    void setIntDataReadyEnabled(bool on) { put(0x38, on ? 1 : 0); }
    void getMotion6(int16_t* ax, int16_t* ay, int16_t* az, int16_t* gx, int16_t* gy, int16_t* gz) { get(0x3B, 14); *ax = two(); *ay = two(); *az = two(); two(); *gx = two(); *gy = two(); *gz = two(); }
    void getAcceleration(int16_t* x, int16_t* y, int16_t* z) { get(0x3B, 6); *x = two(); *y = two(); *z = two(); }
    void getRotation(int16_t* x, int16_t* y, int16_t* z) { get(0x43, 6); *x = two(); *y = two(); *z = two(); }
    int16_t getTemperature() { get(0x41, 2); return two(); }
};

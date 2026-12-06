package com.igormaznitsa.zxpoly.components.sound;

public interface AyBasedSoundDevice {
  int getAyAddress();

  void setAyAddress(int address);

  void setAyRegister(int address, int value);

  int getAyRegister(int address);
}

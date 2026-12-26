/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.bootstrap.profiles.components;

import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.bootstrap.annotation.Setting;

/** Independent discovery fixtures: inactive constructors must have no side effects. */
public final class ComponentFixtures {

  /**
   * Fixture world constructions.
   */
  public static int worldConstructions;
  /**
   * Fixture game constructions.
   */
  public static int gameConstructions;
  /**
   * Fixture setting constructions.
   */
  public static int settingConstructions;
  /**
   * Fixture event constructions.
   */
  public static int eventConstructions;

  /**
   * Fixture contract for service in {@code ComponentFixtures}.
   */
  public interface Service {}

  /**
   * Fixture shared component type used by {@code ComponentFixtures}.
   */
  @Component
  public static class SharedComponent {

      /**
       * Creates the shared component fixture.
       */
      public SharedComponent() {
      }
  }

  /**
   * Fixture world service type used by {@code ComponentFixtures}.
   */
  @Component(profile = "world")
  public static class WorldService implements Service {
    /**
     * Creates the world service fixture.
     */
    public WorldService() {
      worldConstructions++;
    }
  }

  /**
   * Fixture game service type used by {@code ComponentFixtures}.
   */
  @Component(profile = "game")
  public static class GameService implements Service {
    /**
     * Creates the game service fixture.
     */
    public GameService() {
      gameConstructions++;
    }
  }

  /**
   * Fixture world setting type used by {@code ComponentFixtures}.
   */
  @Setting(profile = "world")
  public static class WorldSetting {
    /**
     * Creates the world setting fixture.
     */
    public WorldSetting() {
      settingConstructions++;
    }
  }

  /**
   * Fixture game event handler type used by {@code ComponentFixtures}.
   */
  @EventHandler(profile = "game")
  public static class GameEventHandler {
    /**
     * Creates the game event handler fixture.
     */
    public GameEventHandler() {
      eventConstructions++;
    }
  }

  /**
   * Fixture combined event handler type used by {@code ComponentFixtures}.
   */
  @EventHandler(profile = "world")
  @Component(profile = "game")
  public static class CombinedEventHandler {

      /**
       * Creates the combined event handler fixture.
       */
      public CombinedEventHandler() {
      }
  }

  private ComponentFixtures() {}
}

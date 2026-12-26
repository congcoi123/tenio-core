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

package com.tenio.core.bootstrap.profiles.factories;

import com.tenio.core.bootstrap.annotation.Bean;
import com.tenio.core.bootstrap.annotation.BeanFactory;
import com.tenio.core.bootstrap.annotation.Component;

/** Factory, method and return type restrictions each gate factory invocation. */
public final class FactoryFixtures {

  /**
   * Fixture factory constructions.
   */
  public static int factoryConstructions;
  /**
   * Fixture world invocations.
   */
  public static int worldInvocations;
  /**
   * Fixture game invocations.
   */
  public static int gameInvocations;
  /**
   * Fixture restricted return invocations.
   */
  public static int restrictedReturnInvocations;

  /**
   * Carries {@code origin} for {@code FactoryFixtures}.
   *
   * @param origin origin label carried in the fabricated result
   */
  public record Product(String origin) {}

  /**
   * Fixture contract for game product in {@code FactoryFixtures}.
   */
  @Component(profile = "game")
  public interface GameProduct {}

  /**
   * Fixture game product impl type used by {@code FactoryFixtures}.
   */
  public static class GameProductImpl implements GameProduct {

      /**
       * Creates the game product impl fixture.
       */
      public GameProductImpl() {
      }
  }

  /**
   * Test world factory used by {@code FactoryFixtures}, with {@code worldProduct}, {@code gameProduct}, {@code
   * restrictedReturn} operations.
   */
  @BeanFactory(profile = "world")
  public static class WorldFactory {
    /**
     * Creates the world factory fixture.
     */
    public WorldFactory() {
      factoryConstructions++;
    }

    /**
     * Supplies world product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean(profile = "world")
    public Product worldProduct() {
      worldInvocations++;
      return new Product("world");
    }

    /**
     * Supplies game product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean(value = "game", profile = "game")
    public Product gameProduct() {
      gameInvocations++;
      return new Product("game");
    }

    /**
     * Supplies restricted return for the injection fixture.
     *
     * @return the game product supplied by the fixture
     */
    @Bean
    public GameProduct restrictedReturn() {
      restrictedReturnInvocations++;
      return new GameProductImpl();
    }

    /**
     * Supplies inactive invalid return type for the injection fixture.
     *
     * @return the int supplied by the fixture
     */
    @Bean(profile = "invalid")
    public int inactiveInvalidReturnType() {
      throw new AssertionError("An inactive factory method must never be invoked");
    }
  }

  private FactoryFixtures() {}
}

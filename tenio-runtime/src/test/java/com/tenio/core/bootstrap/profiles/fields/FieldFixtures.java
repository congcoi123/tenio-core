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

package com.tenio.core.bootstrap.profiles.fields;

import com.tenio.core.bootstrap.annotation.Asynchronous;
import com.tenio.core.bootstrap.annotation.Autowired;
import com.tenio.core.bootstrap.annotation.AutowiredAcceptNull;
import com.tenio.core.bootstrap.annotation.AutowiredQualifier;
import com.tenio.core.bootstrap.annotation.Bean;
import com.tenio.core.bootstrap.annotation.BeanFactory;
import com.tenio.core.bootstrap.annotation.Component;

/** Profile selection chooses participation; qualifiers continue to choose bean identities. */
public final class FieldFixtures {

  /**
   * Fixture contract for service in {@code FieldFixtures}.
   */
  public interface Service {}

  /**
   * Fixture contract for missing service in {@code FieldFixtures}.
   */
  public interface MissingService {}

  /**
   * Carries {@code name} for {@code FieldFixtures}.
   *
   * @param name lookup name used by the fixture
   */
  public record Product(String name) {}

  /**
   * Fixture world service type used by {@code FieldFixtures}.
   */
  @Component(profile = "world")
  public static class WorldService implements Service {

      /**
       * Creates the world service fixture.
       */
      public WorldService() {
      }
  }

  /**
   * Fixture game service type used by {@code FieldFixtures}.
   */
  @Component(profile = "game")
  public static class GameService implements Service {

      /**
       * Creates the game service fixture.
       */
      public GameService() {
      }
  }

  /**
   * Test named factory used by {@code FieldFixtures}, with {@code defaultProduct}, {@code namedProduct}, {@code
   * gameOnlyProduct} operations.
   */
  @BeanFactory
  public static class NamedFactory {

    /**
     * Creates the named factory fixture.
     */
    public NamedFactory() {
    }

    /**
     * Supplies default product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean
    public Product defaultProduct() {
      return new Product("default");
    }

    /**
     * Supplies named product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean("world")
    public Product namedProduct() {
      return new Product("named-world");
    }

    /**
     * Supplies game only product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean(value = "game-only", profile = "game")
    public Product gameOnlyProduct() {
      return new Product("named-game");
    }

    /**
     * Supplies null product for the injection fixture.
     *
     * @return the product supplied by the fixture
     */
    @Bean("null-product")
    public Product nullProduct() {
      return null;
    }
  }

  /**
   * Test consumer carrying {@code world}, {@code game}, {@code defaultProduct}, {@code namedProduct}, {@code
   * bothProfiles} for {@code FieldFixtures}.
   */
  @Component
  public static class Consumer {

    /**
     * Creates the consumer fixture.
     */
    public Consumer() {
    }
    /**
     * Dependency injected into this fixture as {@code world}.
     */
    @Autowired(profile = "world")
    @AutowiredQualifier(clazz = WorldService.class)
    public Service world;

    /**
     * Dependency injected into this fixture as {@code game}.
     */
    @Autowired(profile = "game")
    @AutowiredQualifier(clazz = GameService.class)
    public Service game;

    /**
     * Dependency injected into this fixture as {@code defaultProduct}.
     */
    @Autowired
    public Product defaultProduct;

    /**
     * Dependency injected into this fixture as {@code namedProduct}.
     */
    @Autowired
    @AutowiredQualifier(name = "world", profile = "game")
    public Product namedProduct;

    /**
     * Dependency injected into this fixture as {@code bothProfiles}.
     */
    @Autowired(profile = "world")
    @AutowiredQualifier(name = "world", profile = "game")
    public Product bothProfiles;

    /**
     * Dependency injected into this fixture as {@code inactiveRequired}.
     */
    @Autowired(profile = "never")
    public MissingService inactiveRequired;

    /**
     * Dependency injected into this fixture as {@code optionalGame}.
     */
    @AutowiredAcceptNull(profile = "world")
    public GameService optionalGame;

    /**
     * Dependency injected into this fixture as {@code optionalQualifiedGame}.
     */
    @AutowiredAcceptNull
    @AutowiredQualifier(clazz = GameService.class)
    public Service optionalQualifiedGame;

    /**
     * Dependency injected into this fixture as {@code optionalNamedGame}.
     */
    @AutowiredAcceptNull
    @AutowiredQualifier(name = "game-only")
    public Product optionalNamedGame;

    /**
     * Dependency injected into this fixture as {@code optionalNullProduct}.
     */
    @AutowiredAcceptNull
    @AutowiredQualifier(name = "null-product")
    public Product optionalNullProduct;

    /**
     * Dependency injected into this fixture as {@code asynchronousGame}.
     */
    @AutowiredAcceptNull
    @Asynchronous(profile = "game")
    public GameService asynchronousGame;

    /**
     * Dependency injected into this fixture as {@code optionalMissing}.
     */
    @AutowiredAcceptNull
    public MissingService optionalMissing;
  }

  /**
   * Test required game consumer carrying {@code game} for {@code FieldFixtures}.
   */
  @Component(profile = "require-game")
  public static class RequiredGameConsumer {

    /**
     * Creates the required game consumer fixture.
     */
    public RequiredGameConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code game}.
     */
    @Autowired
    @AutowiredQualifier(clazz = GameService.class)
    public Service game;
  }

  /**
   * Test required named game consumer carrying {@code game} for {@code FieldFixtures}.
   */
  @Component(profile = "require-named-game")
  public static class RequiredNamedGameConsumer {

    /**
     * Creates the required named game consumer fixture.
     */
    public RequiredNamedGameConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code game}.
     */
    @Autowired
    @AutowiredQualifier(name = "game-only")
    public Product game;
  }

  /**
   * Test required null product consumer carrying {@code product} for {@code FieldFixtures}.
   */
  @Component(profile = "require-null-product")
  public static class RequiredNullProductConsumer {

    /**
     * Creates the required null product consumer fixture.
     */
    public RequiredNullProductConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code product}.
     */
    @Autowired
    @AutowiredQualifier(name = "null-product")
    public Product product;
  }

  private FieldFixtures() {}
}

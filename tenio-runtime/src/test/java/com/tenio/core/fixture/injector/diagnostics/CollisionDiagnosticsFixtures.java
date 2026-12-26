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

package com.tenio.core.fixture.injector.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tenio.common.data.DataCollection;
import com.tenio.core.bootstrap.annotation.Autowired;
import com.tenio.core.bootstrap.annotation.AutowiredAcceptNull;
import com.tenio.core.bootstrap.annotation.AutowiredQualifier;
import com.tenio.core.bootstrap.annotation.Bean;
import com.tenio.core.bootstrap.annotation.BeanFactory;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.RestController;
import com.tenio.core.bootstrap.annotation.RestMapping;
import com.tenio.core.bootstrap.annotation.SystemCommand;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.command.system.AbstractSystemCommandHandler;
import com.tenio.core.entity.Player;
import com.tenio.core.utility.HttpUtility;
import jakarta.servlet.http.HttpServlet;
import java.io.Serializable;
import java.util.List;

/** Isolated registrations distinguishing harmless overlap from an ambiguous dependency. */
public final class CollisionDiagnosticsFixtures {

  private CollisionDiagnosticsFixtures() {
  }

  /**
   * Test serializable factory used by {@code CollisionDiagnosticsFixtures}, with {@code mapper}, {@code http}
   * operations.
   */
  @BeanFactory(profile = {"serializable-unused", "serializable-required", "inactive-fields"})
  public static class SerializableFactory {

    /**
     * Creates the serializable factory fixture.
     */
    public SerializableFactory() {
    }

    /**
     * Supplies mapper for the injection fixture.
     *
     * @return the object mapper supplied by the fixture
     */
    @Bean
    public ObjectMapper mapper() {
      return new ObjectMapper();
    }

    /**
     * Supplies http for the injection fixture.
     *
     * @return the http utility supplied by the fixture
     */
    @Bean
    public HttpUtility http() {
      return HttpUtility.INSTANCE;
    }
  }

  /**
   * Test serializable target carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "serializable-required")
  public static class SerializableTarget {

    /**
     * Creates the serializable target fixture.
     */
    public SerializableTarget() {
    }
    /**
     * Dependency injected into this fixture as {@code dependency}.
     */
    @Autowired public Serializable dependency;
  }

  /**
   * Test inactive consumer carrying {@code required}, {@code optional} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "inactive-fields")
  public static class InactiveConsumer {

    /**
     * Creates the inactive consumer fixture.
     */
    public InactiveConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code required}.
     */
    @Autowired(profile = "excluded") public Serializable required;
    /**
     * Dependency injected into this fixture as {@code optional}.
     */
    @AutowiredAcceptNull(profile = "excluded") public Serializable optional;
  }

  /**
   * Fixture contract for service in {@code CollisionDiagnosticsFixtures}.
   */
  public interface Service {
  }

  /**
   * Fixture first service type used by {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = {
      "service-unused", "service-qualified", "service-optional", "service-inherited"})
  public static class FirstService implements Service {

      /**
       * Creates the first service fixture.
       */
      public FirstService() {
      }
  }

  /**
   * Fixture second service type used by {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = {
      "service-unused", "service-qualified", "service-optional", "service-inherited"})
  public static class SecondService implements Service {

      /**
       * Creates the second service fixture.
       */
      public SecondService() {
      }
  }

  /**
   * Test qualified consumer carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "service-qualified")
  public static class QualifiedConsumer {

    /**
     * Creates the qualified consumer fixture.
     */
    public QualifiedConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code dependency}.
     */
    @Autowired
    @AutowiredQualifier(clazz = FirstService.class)
    public Service dependency;
  }

  /**
   * Test optional consumer carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "service-optional")
  public static class OptionalConsumer {

    /**
     * Creates the optional consumer fixture.
     */
    public OptionalConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code dependency}.
     */
    @AutowiredAcceptNull public Service dependency;
  }

  /**
   * Test inherited parent carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  public abstract static class InheritedParent {

    /**
     * Creates the inherited parent fixture.
     */
    public InheritedParent() {
    }
    @Autowired private Service dependency;
  }

  /**
   * Fixture inherited consumer type used by {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "service-inherited")
  public static class InheritedConsumer extends InheritedParent {

      /**
       * Creates the inherited consumer fixture.
       */
      public InheritedConsumer() {
      }
  }

  /**
   * Fixture contract for named service in {@code CollisionDiagnosticsFixtures}.
   */
  public interface NamedService {
  }

  /**
   * Fixture named product type used by {@code CollisionDiagnosticsFixtures}.
   */
  public static class NamedProduct implements NamedService {

      /**
       * Creates the named product fixture.
       */
      public NamedProduct() {
      }
  }

  /**
   * Test named factory used by {@code CollisionDiagnosticsFixtures}, with {@code blue}, {@code red} operations.
   */
  @BeanFactory(profile = "name-qualified")
  public static class NamedFactory {

    /**
     * Creates the named factory fixture.
     */
    public NamedFactory() {
    }

    /**
     * Supplies blue for the injection fixture.
     *
     * @return the named service supplied by the fixture
     */
    @Bean("blue")
    public NamedService blue() {
      return new NamedProduct();
    }

    /**
     * Supplies red for the injection fixture.
     *
     * @return the named service supplied by the fixture
     */
    @Bean("red")
    public NamedService red() {
      return new NamedProduct();
    }
  }

  /**
   * Test named consumer carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "name-qualified")
  public static class NamedConsumer {

    /**
     * Creates the named consumer fixture.
     */
    public NamedConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code dependency}.
     */
    @Autowired
    @AutowiredQualifier(name = "blue")
    public NamedService dependency;
  }

  /**
   * Fixture contract for runtime service in {@code CollisionDiagnosticsFixtures}.
   */
  public interface RuntimeService {
  }

  /**
   * Fixture contract for runtime alias in {@code CollisionDiagnosticsFixtures}.
   */
  public interface RuntimeAlias extends RuntimeService {
  }

  /**
   * Fixture runtime product type used by {@code CollisionDiagnosticsFixtures}.
   */
  public static class RuntimeProduct implements RuntimeAlias {

      /**
       * Creates the runtime product fixture.
       */
      public RuntimeProduct() {
      }
  }

  /**
   * Test runtime factory used by {@code CollisionDiagnosticsFixtures}, with {@code first}, {@code second} operations.
   */
  @BeanFactory(profile = "runtime-qualified-ambiguous")
  public static class RuntimeFactory {

    /**
     * Creates the runtime factory fixture.
     */
    public RuntimeFactory() {
    }

    /**
     * Supplies first for the injection fixture.
     *
     * @return the runtime service supplied by the fixture
     */
    @Bean("chosen")
    public RuntimeService first() {
      return new RuntimeProduct();
    }

    /**
     * Supplies second for the injection fixture.
     *
     * @return the runtime alias supplied by the fixture
     */
    @Bean("chosen")
    public RuntimeAlias second() {
      return new RuntimeProduct();
    }
  }

  /**
   * Test runtime consumer carrying {@code dependency} for {@code CollisionDiagnosticsFixtures}.
   */
  @Component(profile = "runtime-qualified-ambiguous")
  public static class RuntimeConsumer {

    /**
     * Creates the runtime consumer fixture.
     */
    public RuntimeConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code dependency}.
     */
    @Autowired
    @AutowiredQualifier(name = "chosen", clazz = RuntimeProduct.class)
    public RuntimeService dependency;
  }

  /**
   * Test duplicate factory used by {@code CollisionDiagnosticsFixtures}, with {@code first}, {@code second}
   * operations.
   */
  @BeanFactory(profile = "duplicate-beans")
  public static class DuplicateFactory {

    /**
     * Creates the duplicate factory fixture.
     */
    public DuplicateFactory() {
    }

    /**
     * Supplies first for the injection fixture.
     *
     * @return the named service supplied by the fixture
     */
    @Bean("duplicate")
    public NamedService first() {
      return new NamedProduct();
    }

    /**
     * Supplies second for the injection fixture.
     *
     * @return the named service supplied by the fixture
     */
    @Bean("duplicate")
    public NamedService second() {
      return new NamedProduct();
    }
  }

  /**
   * Test first client used by {@code CollisionDiagnosticsFixtures}, with {@code execute} operations.
   */
  @ClientCommand(value = 84, profile = "duplicate-commands")
  public static class FirstClient extends AbstractClientCommandHandler<Player, DataCollection> {

    /**
     * Creates the first client fixture.
     */
    public FirstClient() {
    }
    @Override
    public void execute(Player player, DataCollection message) {
    }
  }

  /**
   * Test second client used by {@code CollisionDiagnosticsFixtures}, with {@code execute} operations.
   */
  @ClientCommand(value = 84, profile = "duplicate-commands")
  public static class SecondClient extends AbstractClientCommandHandler<Player, DataCollection> {

    /**
     * Creates the second client fixture.
     */
    public SecondClient() {
    }
    @Override
    public void execute(Player player, DataCollection message) {
    }
  }

  /**
   * Test first system used by {@code CollisionDiagnosticsFixtures}, with {@code execute} operations.
   */
  @SystemCommand(label = "diagnostics-status", profile = "duplicate-commands")
  public static class FirstSystem extends AbstractSystemCommandHandler {

    /**
     * Creates the first system fixture.
     */
    public FirstSystem() {
    }
    @Override
    public void execute(List<String> arguments) {
    }
  }

  /**
   * Test second system used by {@code CollisionDiagnosticsFixtures}, with {@code execute} operations.
   */
  @SystemCommand(label = "diagnostics-status", profile = "duplicate-commands")
  public static class SecondSystem extends AbstractSystemCommandHandler {

    /**
     * Creates the second system fixture.
     */
    public SecondSystem() {
    }
    @Override
    public void execute(List<String> arguments) {
    }
  }

  /**
   * Test first controller used by {@code CollisionDiagnosticsFixtures}, with {@code status} operations.
   */
  @RestController(value = "/diagnostics", profile = "duplicate-rest")
  public static class FirstController {

    /**
     * Creates the first controller fixture.
     */
    public FirstController() {
    }

    /**
     * Supplies status for the fixture.
     *
     * @return the http servlet supplied by the fixture
     */
    @RestMapping("/same")
    public HttpServlet status() {
      return new HttpServlet() {};
    }
  }

  /**
   * Test second controller used by {@code CollisionDiagnosticsFixtures}, with {@code status} operations.
   */
  @RestController(value = "diagnostics/", profile = "duplicate-rest")
  public static class SecondController {

    /**
     * Creates the second controller fixture.
     */
    public SecondController() {
    }

    /**
     * Supplies status for the fixture.
     *
     * @return the http servlet supplied by the fixture
     */
    @RestMapping("same/")
    public HttpServlet status() {
      return new HttpServlet() {};
    }
  }
}

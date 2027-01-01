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

package com.tenio.core.fixture.injector.circular;

import com.tenio.core.bootstrap.annotation.Autowired;
import com.tenio.core.bootstrap.annotation.AutowiredAcceptNull;
import com.tenio.core.bootstrap.annotation.AutowiredQualifier;
import com.tenio.core.bootstrap.annotation.Bean;
import com.tenio.core.bootstrap.annotation.BeanFactory;
import com.tenio.core.bootstrap.annotation.Component;

/** Isolated dependency graphs for initialization-time circular field injection. */
public final class CircularDependenciesFixtures {

  /**
   * Fixture contract for missing in {@code CircularDependenciesFixtures}.
   */
  public interface Missing {
  }

  /**
   * Fixture leaf type used by {@code CircularDependenciesFixtures}.
   */
  @Component
  public static class Leaf {

      /**
       * Creates the leaf fixture.
       */
      public Leaf() {
      }
  }

  /**
   * Test self node carrying {@code self}, {@code leaf}, {@code excluded} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "self")
  public static class SelfNode {

    /**
     * Creates the self node fixture.
     */
    public SelfNode() {
    }
    /**
     * Dependency injected into this fixture as {@code self}.
     */
    @Autowired public SelfNode self;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
    /**
     * Dependency injected into this fixture as {@code excluded}.
     */
    @Autowired(profile = "excluded") public Missing excluded;
  }

  /**
   * Test mutual a carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "mutual")
  public static class MutualA {

    /**
     * Creates the mutual A fixture.
     */
    public MutualA() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired public MutualB peer;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test mutual b carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "mutual")
  public static class MutualB {

    /**
     * Creates the mutual B fixture.
     */
    public MutualB() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired public MutualA peer;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test three a carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeA {

    /**
     * Creates the three A fixture.
     */
    public ThreeA() {
    }
    /**
     * Dependency injected into this fixture as {@code next}.
     */
    @Autowired public ThreeB next;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test three b carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeB {

    /**
     * Creates the three B fixture.
     */
    public ThreeB() {
    }
    /**
     * Dependency injected into this fixture as {@code next}.
     */
    @Autowired public ThreeC next;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test three c carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeC {

    /**
     * Creates the three C fixture.
     */
    public ThreeC() {
    }
    /**
     * Dependency injected into this fixture as {@code next}.
     */
    @Autowired public ThreeA next;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test optional a carrying {@code peer}, {@code missing}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "optional")
  public static class OptionalA {

    /**
     * Creates the optional A fixture.
     */
    public OptionalA() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @AutowiredAcceptNull public OptionalB peer;
    /**
     * Dependency injected into this fixture as {@code missing}.
     */
    @AutowiredAcceptNull public Missing missing;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test optional b carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "optional")
  public static class OptionalB {

    /**
     * Creates the optional B fixture.
     */
    public OptionalB() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired public OptionalA peer;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test lazy named node carrying {@code secondary}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "lazy-named")
  public static class LazyNamedNode {

    /**
     * Creates the lazy named node fixture.
     */
    public LazyNamedNode() {
    }
    /**
     * Dependency injected into this fixture as {@code secondary}.
     */
    @Autowired
    @AutowiredQualifier(name = "secondary")
    public LazyNamedNode secondary;

    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Fixture contract for named contract in {@code CircularDependenciesFixtures}.
   */
  public interface NamedContract {
  }

  /**
   * Test named parent used by {@code CircularDependenciesFixtures}, with {@code inheritedLeaf} operations.
   */
  public abstract static class NamedParent {

    /**
     * Creates the named parent fixture.
     */
    public NamedParent() {
    }
    @Autowired private Leaf inheritedLeaf;

    /**
     * Supplies inherited leaf for the fixture.
     *
     * @return the leaf supplied by the fixture
     */
    public Leaf inheritedLeaf() {
      return inheritedLeaf;
    }
  }

  /**
   * Test named blue carrying {@code peer} for {@code CircularDependenciesFixtures}.
   */
  public static class NamedBlue extends NamedParent implements NamedContract {

    /**
     * Creates the named blue fixture.
     */
    public NamedBlue() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired
    @AutowiredQualifier(name = "red")
    public NamedContract peer;
  }

  /**
   * Test named red carrying {@code peer} for {@code CircularDependenciesFixtures}.
   */
  public static class NamedRed extends NamedParent implements NamedContract {

    /**
     * Creates the named red fixture.
     */
    public NamedRed() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired
    @AutowiredQualifier(name = "blue")
    public NamedContract peer;
  }

  /**
   * Test named factory used by {@code CircularDependenciesFixtures}, with {@code blue}, {@code red} operations.
   */
  @BeanFactory(profile = "named-factory")
  public static class NamedFactory {

    /**
     * Creates the named factory fixture.
     */
    public NamedFactory() {
    }

    /**
     * Supplies blue for the injection fixture.
     *
     * @return the named contract supplied by the fixture
     */
    @Bean("blue")
    public NamedContract blue() {
      return new NamedBlue();
    }

    /**
     * Supplies red for the injection fixture.
     *
     * @return the named contract supplied by the fixture
     */
    @Bean("red")
    public NamedContract red() {
      return new NamedRed();
    }
  }

  /**
   * Test named consumer carrying {@code blue}, {@code red} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "named-factory")
  public static class NamedConsumer {

    /**
     * Creates the named consumer fixture.
     */
    public NamedConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code blue}.
     */
    @Autowired
    @AutowiredQualifier(name = "blue")
    public NamedContract blue;

    /**
     * Dependency injected into this fixture as {@code red}.
     */
    @Autowired
    @AutowiredQualifier(name = "red")
    public NamedContract red;
  }

  /**
   * Fixture contract for runtime contract in {@code CircularDependenciesFixtures}.
   */
  public interface RuntimeContract {
  }

  /**
   * Test runtime parent used by {@code CircularDependenciesFixtures}, with {@code inheritedLeaf} operations.
   */
  public abstract static class RuntimeParent {

    /**
     * Creates the runtime parent fixture.
     */
    public RuntimeParent() {
    }
    @Autowired private Leaf inheritedLeaf;

    /**
     * Supplies inherited leaf for the fixture.
     *
     * @return the leaf supplied by the fixture
     */
    public Leaf inheritedLeaf() {
      return inheritedLeaf;
    }
  }

  /**
   * Test runtime product carrying {@code self}, {@code ownLeaf} for {@code CircularDependenciesFixtures}.
   */
  public static class RuntimeProduct extends RuntimeParent implements RuntimeContract {

    /**
     * Creates the runtime product fixture.
     */
    public RuntimeProduct() {
    }
    /**
     * Dependency injected into this fixture as {@code self}.
     */
    @Autowired public RuntimeContract self;
    /**
     * Dependency injected into this fixture as {@code ownLeaf}.
     */
    @Autowired public Leaf ownLeaf;
  }

  /**
   * Test runtime factory used by {@code CircularDependenciesFixtures}, with {@code product} operations.
   */
  @BeanFactory(profile = "runtime-root")
  public static class RuntimeFactory {

    /**
     * Creates the runtime factory fixture.
     */
    public RuntimeFactory() {
    }

    /**
     * Supplies product for the injection fixture.
     *
     * @return the runtime contract supplied by the fixture
     */
    @Bean
    public RuntimeContract product() {
      return new RuntimeProduct();
    }
  }

  /**
   * Fixture contract for alias contract in {@code CircularDependenciesFixtures}.
   */
  public interface AliasContract {
  }

  /**
   * Fixture contract for alias view in {@code CircularDependenciesFixtures}.
   */
  public interface AliasView {
  }

  /**
   * Test aliased product carrying {@code self}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  public static class AliasedProduct implements AliasContract, AliasView {

    /**
     * Creates the aliased product fixture.
     */
    public AliasedProduct() {
    }
    /**
     * Dependency injected into this fixture as {@code self}.
     */
    @Autowired public AliasContract self;
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test alias factory used by {@code CircularDependenciesFixtures}, with {@code contract}, {@code view} operations.
   */
  @BeanFactory(profile = "aliases")
  public static class AliasFactory {

    /**
     * Creates the alias factory fixture.
     */
    public AliasFactory() {
      this.shared = new AliasedProduct();
    }
    private final AliasedProduct shared;

    /**
     * Supplies contract for the injection fixture.
     *
     * @return the alias contract supplied by the fixture
     */
    @Bean
    public AliasContract contract() {
      return shared;
    }

    /**
     * Supplies view for the injection fixture.
     *
     * @return the alias view supplied by the fixture
     */
    @Bean
    public AliasView view() {
      return shared;
    }
  }

  /**
   * Fixture contract for equal contract in {@code CircularDependenciesFixtures}.
   */
  public interface EqualContract {
  }

  /**
   * Test equal product used by {@code CircularDependenciesFixtures}, with {@code equals}, {@code hashCode}
   * operations.
   */
  public static class EqualProduct implements EqualContract {

    /**
     * Creates the equal product fixture.
     */
    public EqualProduct() {
    }
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;

    @Override
    public boolean equals(Object other) {
      return other instanceof EqualProduct;
    }

    @Override
    public int hashCode() {
      return 17;
    }
  }

  /**
   * Test equal factory used by {@code CircularDependenciesFixtures}, with {@code left}, {@code right} operations.
   */
  @BeanFactory(profile = "equal-products")
  public static class EqualFactory {

    /**
     * Creates the equal factory fixture.
     */
    public EqualFactory() {
    }

    /**
     * Supplies left for the injection fixture.
     *
     * @return the equal contract supplied by the fixture
     */
    @Bean("left")
    public EqualContract left() {
      return new EqualProduct();
    }

    /**
     * Supplies right for the injection fixture.
     *
     * @return the equal contract supplied by the fixture
     */
    @Bean("right")
    public EqualContract right() {
      return new EqualProduct();
    }
  }

  /**
   * Test null companion carrying {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  public static class NullCompanion {

    /**
     * Creates the null companion fixture.
     */
    public NullCompanion() {
    }
    /**
     * Dependency injected into this fixture as {@code leaf}.
     */
    @Autowired public Leaf leaf;
  }

  /**
   * Test null factory used by {@code CircularDependenciesFixtures}, with {@code absent}, {@code companion}
   * operations.
   */
  @BeanFactory(profile = "null-products")
  public static class NullFactory {

    /**
     * Creates the null factory fixture.
     */
    public NullFactory() {
    }

    /**
     * Supplies absent for the injection fixture.
     *
     * @return the missing supplied by the fixture
     */
    @Bean
    public Missing absent() {
      return null;
    }

    /**
     * Supplies companion for the injection fixture.
     *
     * @return the null companion supplied by the fixture
     */
    @Bean
    public NullCompanion companion() {
      return new NullCompanion();
    }
  }

  /**
   * Test broken a carrying {@code peer} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "broken-cycle")
  public static class BrokenA {

    /**
     * Creates the broken A fixture.
     */
    public BrokenA() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired public BrokenB peer;
  }

  /**
   * Test broken b carrying {@code peer}, {@code missing} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "broken-cycle")
  public static class BrokenB {

    /**
     * Creates the broken B fixture.
     */
    public BrokenB() {
    }
    /**
     * Dependency injected into this fixture as {@code peer}.
     */
    @Autowired public BrokenA peer;
    /**
     * Dependency injected into this fixture as {@code missing}.
     */
    @Autowired public Missing missing;
  }

  /**
   * Fixture contract for optional product contract in {@code CircularDependenciesFixtures}.
   */
  public interface OptionalProductContract {
  }

  /**
   * Test broken optional product carrying {@code missing} for {@code CircularDependenciesFixtures}.
   */
  public static class BrokenOptionalProduct implements OptionalProductContract {

    /**
     * Creates the broken optional product fixture.
     */
    public BrokenOptionalProduct() {
    }
    /**
     * Dependency injected into this fixture as {@code missing}.
     */
    @Autowired public Missing missing;
  }

  /**
   * Test broken optional factory used by {@code CircularDependenciesFixtures}, with {@code product} operations.
   */
  @BeanFactory(profile = "optional-broken-child")
  public static class BrokenOptionalFactory {

    /**
     * Creates the broken optional factory fixture.
     */
    public BrokenOptionalFactory() {
    }

    /**
     * Supplies product for the injection fixture.
     *
     * @return the optional product contract supplied by the fixture
     */
    @Bean
    public OptionalProductContract product() {
      return new BrokenOptionalProduct();
    }
  }

  /**
   * Test optional consumer carrying {@code product} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "optional-broken-child")
  public static class OptionalConsumer {

    /**
     * Creates the optional consumer fixture.
     */
    public OptionalConsumer() {
    }
    /**
     * Dependency injected into this fixture as {@code product}.
     */
    @AutowiredAcceptNull public OptionalProductContract product;
  }

  private CircularDependenciesFixtures() {
  }
}

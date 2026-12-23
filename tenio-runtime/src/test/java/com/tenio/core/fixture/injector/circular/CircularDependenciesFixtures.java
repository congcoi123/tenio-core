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
  }

  /**
   * Test self node carrying {@code self}, {@code leaf}, {@code excluded} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "self")
  public static class SelfNode {
    @Autowired public SelfNode self;
    @Autowired public Leaf leaf;
    @Autowired(profile = "excluded") public Missing excluded;
  }

  /**
   * Test mutual a carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "mutual")
  public static class MutualA {
    @Autowired public MutualB peer;
    @Autowired public Leaf leaf;
  }

  /**
   * Test mutual b carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "mutual")
  public static class MutualB {
    @Autowired public MutualA peer;
    @Autowired public Leaf leaf;
  }

  /**
   * Test three a carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeA {
    @Autowired public ThreeB next;
    @Autowired public Leaf leaf;
  }

  /**
   * Test three b carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeB {
    @Autowired public ThreeC next;
    @Autowired public Leaf leaf;
  }

  /**
   * Test three c carrying {@code next}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "three")
  public static class ThreeC {
    @Autowired public ThreeA next;
    @Autowired public Leaf leaf;
  }

  /**
   * Test optional a carrying {@code peer}, {@code missing}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "optional")
  public static class OptionalA {
    @AutowiredAcceptNull public OptionalB peer;
    @AutowiredAcceptNull public Missing missing;
    @Autowired public Leaf leaf;
  }

  /**
   * Test optional b carrying {@code peer}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "optional")
  public static class OptionalB {
    @Autowired public OptionalA peer;
    @Autowired public Leaf leaf;
  }

  /**
   * Test lazy named node carrying {@code secondary}, {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "lazy-named")
  public static class LazyNamedNode {
    @Autowired
    @AutowiredQualifier(name = "secondary")
    public LazyNamedNode secondary;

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
    @Autowired private Leaf inheritedLeaf;

    public Leaf inheritedLeaf() {
      return inheritedLeaf;
    }
  }

  /**
   * Test named blue carrying {@code peer} for {@code CircularDependenciesFixtures}.
   */
  public static class NamedBlue extends NamedParent implements NamedContract {
    @Autowired
    @AutowiredQualifier(name = "red")
    public NamedContract peer;
  }

  /**
   * Test named red carrying {@code peer} for {@code CircularDependenciesFixtures}.
   */
  public static class NamedRed extends NamedParent implements NamedContract {
    @Autowired
    @AutowiredQualifier(name = "blue")
    public NamedContract peer;
  }

  /**
   * Test named factory used by {@code CircularDependenciesFixtures}, with {@code blue}, {@code red} operations.
   */
  @BeanFactory(profile = "named-factory")
  public static class NamedFactory {
    @Bean("blue")
    public NamedContract blue() {
      return new NamedBlue();
    }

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
    @Autowired
    @AutowiredQualifier(name = "blue")
    public NamedContract blue;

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
    @Autowired private Leaf inheritedLeaf;

    public Leaf inheritedLeaf() {
      return inheritedLeaf;
    }
  }

  /**
   * Test runtime product carrying {@code self}, {@code ownLeaf} for {@code CircularDependenciesFixtures}.
   */
  public static class RuntimeProduct extends RuntimeParent implements RuntimeContract {
    @Autowired public RuntimeContract self;
    @Autowired public Leaf ownLeaf;
  }

  /**
   * Test runtime factory used by {@code CircularDependenciesFixtures}, with {@code product} operations.
   */
  @BeanFactory(profile = "runtime-root")
  public static class RuntimeFactory {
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
    @Autowired public AliasContract self;
    @Autowired public Leaf leaf;
  }

  /**
   * Test alias factory used by {@code CircularDependenciesFixtures}, with {@code contract}, {@code view} operations.
   */
  @BeanFactory(profile = "aliases")
  public static class AliasFactory {
    private final AliasedProduct shared = new AliasedProduct();

    @Bean
    public AliasContract contract() {
      return shared;
    }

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
    @Bean("left")
    public EqualContract left() {
      return new EqualProduct();
    }

    @Bean("right")
    public EqualContract right() {
      return new EqualProduct();
    }
  }

  /**
   * Test null companion carrying {@code leaf} for {@code CircularDependenciesFixtures}.
   */
  public static class NullCompanion {
    @Autowired public Leaf leaf;
  }

  /**
   * Test null factory used by {@code CircularDependenciesFixtures}, with {@code absent}, {@code companion}
   * operations.
   */
  @BeanFactory(profile = "null-products")
  public static class NullFactory {
    @Bean
    public Missing absent() {
      return null;
    }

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
    @Autowired public BrokenB peer;
  }

  /**
   * Test broken b carrying {@code peer}, {@code missing} for {@code CircularDependenciesFixtures}.
   */
  @Component(profile = "broken-cycle")
  public static class BrokenB {
    @Autowired public BrokenA peer;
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
    @Autowired public Missing missing;
  }

  /**
   * Test broken optional factory used by {@code CircularDependenciesFixtures}, with {@code product} operations.
   */
  @BeanFactory(profile = "optional-broken-child")
  public static class BrokenOptionalFactory {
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
    @AutowiredAcceptNull public OptionalProductContract product;
  }

  private CircularDependenciesFixtures() {
  }
}

import { Canvas, useFrame } from "@react-three/fiber";
import { Float, OrbitControls, Sparkles } from "@react-three/drei";
import { useRef } from "react";
import * as THREE from "three";

function Orb() {
  const orbRef = useRef<THREE.Mesh>(null);
  const ringRef = useRef<THREE.Mesh>(null);

  useFrame((_, delta) => {
    if (orbRef.current) {
      orbRef.current.rotation.y += delta * 0.35;
      orbRef.current.rotation.x += delta * 0.12;
    }

    if (ringRef.current) {
      ringRef.current.rotation.z += delta * 0.25;
      ringRef.current.rotation.x += delta * 0.15;
    }
  });

  return (
    <group>
      {/* Core */}
      <mesh ref={orbRef}>
        <icosahedronGeometry args={[1.45, 5]} />
        <meshStandardMaterial
          color="#6366f1"
          emissive="#4f46e5"
          emissiveIntensity={2}
          roughness={0.2}
          metalness={0.7}
          wireframe
        />
      </mesh>

      {/* Inner energy core */}
      <mesh scale={0.72}>
        <sphereGeometry args={[1, 32, 32]} />
        <meshStandardMaterial
          color="#111827"
          emissive="#00e5ff"
          emissiveIntensity={2.5}
          transparent
          opacity={0.8}
        />
      </mesh>

      {/* Rotating ring */}
      <mesh ref={ringRef} rotation={[Math.PI / 2.5, 0, 0]}>
        <torusGeometry args={[1.9, 0.018, 16, 100]} />
        <meshBasicMaterial
          color="#00e5ff"
          transparent
          opacity={0.7}
        />
      </mesh>

      <mesh rotation={[0.8, 0.4, 0]}>
        <torusGeometry args={[2.25, 0.01, 16, 100]} />
        <meshBasicMaterial
          color="#7c3aed"
          transparent
          opacity={0.45}
        />
      </mesh>

      {/* Lighting */}
      <pointLight
        position={[2, 2, 3]}
        intensity={5}
        distance={8}
        color="#6366f1"
      />

      <pointLight
        position={[-2, -1, 2]}
        intensity={4}
        distance={7}
        color="#00e5ff"
      />
    </group>
  );
}

export default function AIOrb() {
  return (
    <div className="relative h-[480px] w-full max-w-[620px] sm:h-[560px]">
      {/* Ambient glow */}
      <div
        className="
          absolute
          left-1/2
          top-1/2
          h-64
          w-64
          -translate-x-1/2
          -translate-y-1/2
          rounded-full
          bg-indigo-500/20
          blur-[100px]
        "
      />

      <Canvas
        camera={{
          position: [0, 0, 6],
          fov: 45,
        }}
        dpr={[1, 2]}
      >
        <ambientLight intensity={0.4} />

        <Float
          speed={1.5}
          rotationIntensity={0.35}
          floatIntensity={0.6}
        >
          <Orb />
        </Float>

        <Sparkles
          count={100}
          scale={5}
          size={1.5}
          speed={0.25}
          color="#7df9ff"
        />

        <OrbitControls
          enableZoom={false}
          enablePan={false}
          autoRotate
          autoRotateSpeed={0.4}
        />
      </Canvas>

      {/* Floating agent indicators */}
      <div className="absolute left-[8%] top-[18%] rounded-xl border border-white/10 bg-white/[0.05] px-3 py-2 text-xs text-white/60 backdrop-blur-xl">
        <span className="mr-2 inline-block h-1.5 w-1.5 rounded-full bg-emerald-400" />
        Architecture Agent
      </div>

      <div className="absolute bottom-[18%] right-[5%] rounded-xl border border-white/10 bg-white/[0.05] px-3 py-2 text-xs text-white/60 backdrop-blur-xl">
        <span className="mr-2 inline-block h-1.5 w-1.5 rounded-full bg-cyan-400" />
        AI Engineering Core
      </div>
    </div>
  );
}